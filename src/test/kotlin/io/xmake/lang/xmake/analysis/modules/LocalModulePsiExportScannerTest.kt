package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class LocalModulePsiExportScannerTest : XMakeTestCase() {

    fun testSandboxExportsFollowEachGlobalSlotAndItsLastWrite() {
        val source = """
            local t, hidden = {}
            function replaced() end
            hidden, t.field, first, replaced = function() end, function() end, function() end, (function() end)
            function removed() end
            function cleared() end
            removed, cleared = false
            local first
            first = nil
            local function helper() end
            function helper() end
        """.trimIndent()
        val exports = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, source)
        assertEquals(setOf("first", "replaced"), exports.map { it.name }.toSet())
        for (export in exports) {
            assertEquals(export.name, source.indexOf(export.name, source.indexOf("t.field")), export.declarationOffset)
        }
    }

    fun testReturnedTableFollowsParallelAssignmentsAndUsesTheLastMemberWrite() {
        val source = """
            local M, N
            M, N = { hidden = true }, { version = 1, gone = true }
            M, N = N, M
            function M.run() end
            M.run, M.gone, public = false, nil, function() end
            local alias = M
            M, M.extra = N, function() end
        """.trimIndent()
        fun members(name: String) = LocalModuleExportExtractor.extractReturnedTableFacts(project, "$source\nreturn $name")
        assertEquals(listOf("hidden"), members("M").map { it.name })
        val exports = members("alias")
        assertEquals(setOf("version", "run", "extra"), exports.map { it.name }.toSet())
        assertEquals(source.indexOf("run,"), exports.single { it.name == "run" }.declarationOffset)
    }

    fun testCoreTableIgnoresDeadRebindingsAndBlockLocalShadows() {
        val source = """
            local M
            M = { version = 1 }
            if false then M = other end
            do
                local M
                M = { hidden = true }
                function M.shadow() end
            end
            function M.run() end
            function M.run() end
            return M
        """.trimIndent()
        val exports = LocalModuleExportExtractor.extractReturnedTableFacts(project, source)
        assertEquals(setOf("run", "version"), exports.map { it.name }.toSet())
        assertEquals(source.lastIndexOf("run()"), exports.single { it.name == "run" }.declarationOffset)
    }

    fun testScansTheKnownDeclarations() {
        val file = requireNotNull(
            LocalModuleTextPsiParser.parse(
                """
                function exported()
                end
                dynamic = make_api()
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, emptySet()))

        assertEquals(listOf("exported"), extraction.publicFunctionDeclarations.map { it.name })
    }

    fun testFiltersPrivateAndScriptApiNamesAndDuplicateNames() {
        val file = requireNotNull(
            LocalModuleTextPsiParser.parse(
                """
                function _private()
                end
                function import()
                end
                function exported()
                end
                function exported()
                end
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, setOf("import")))

        assertEquals(listOf("exported"), extraction.publicFunctionDeclarations.map { it.name })
    }

    /** A script carries two export lists, and which one `import` returns depends on how xmake
     *  loads it: in a sandbox the public functions new to the script, without one the local table
     *  the script returns. */
    fun testKeepsThePublicFunctionsApartFromTheLocalTableMembers() {
        val file = requireNotNull(
            LocalModuleTextPsiParser.parse(
                """
                local M = {}
                function M.member()
                end
                M.other = function() end
                function plain()
                end
                return M
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, emptySet()))

        assertEquals(listOf("plain"), extraction.publicFunctionDeclarations.map { it.name })
        assertEquals(listOf("member", "other"), extraction.tableMemberDeclarations.map { it.name })
    }

    /** The module table is read from the local's initializer slot, and a member from its
     *  assignment-target slot; nearby text that only looks like the same shape stays out. */
    fun testReadsModuleTableAndMembersFromPsiSlots() {
        val file = requireNotNull(
            LocalModuleTextPsiParser.parse(
                """
                local M = {}
                local N = make_table()
                M.encode = function() end
                if false then M.dead = function() end end
                N.hidden = function() end
                return M
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, emptySet()))

        assertEquals(listOf("encode"), extraction.tableMemberDeclarations.map { it.name })
    }

    /** Core modules can premerge their returned table with the global it fills. */
    fun testReadsThePremergedCoreModuleTable() {
        val file = requireNotNull(
            LocalModuleTextPsiParser.parse(
                """
                local core_base_json = core_base_json or {}
                function core_base_json.decode() end
                core_base_json.null = make_null()
                return core_base_json
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, emptySet()))

        assertEquals(setOf("decode", "null"), extraction.tableMemberDeclarations.map { it.name }.toSet())
    }

    fun testDoesNotGuessATableFromMissingNestedOrDynamicReturns() {
        val script = """
            local M = {}
            local other = {}
            function M.run() return M end
            other.hidden = true
            local text = "return M"
            -- return M
        """.trimIndent()
        for (ending in listOf(
            "", "return", "return nil", "return unknown", "return M.run", "return M.run()",
            "return choose(M)", "return M or other", "return flag and M or other",
            "if flag then return M end", "if flag then return other end return M",
            "do return M end", "M = unknown() return M", "local M = unknown() return M",
            "if flag then M = other end return M",
            "local setmetatable = factory return setmetatable(M, {})",
        )) {
            assertTrue(ending, LocalModuleExportExtractor.extractReturnedTableFacts(project, "$script\n$ending").isEmpty())
        }
    }

    fun testConstructorKeysAreDirectPublicMembersEvenWhenNamedLikeSandboxGlobals() {
        val script = """
            return {
                print = function() return { hidden = true } end,
                ["open"] = open_file,
                nested = { secret = true },
                [computed] = false, _private = true, positional
            }
        """.trimIndent()
        val exports = LocalModuleExportExtractor.extractReturnedTableFacts(project, script)
        assertEquals(listOf("print", "open", "nested"), exports.map { it.name })
    }

    fun testCoreLoaderTakesFirstResultAndPreservesTableIdentity() {
        val script = """
            local M = { version = 1 }
            local alias = M
            M.run = fallback
            function M.run() end
            local M = {}
            function M.hidden() end
            return setmetatable((alias), {}), M
        """.trimIndent()
        val exports = LocalModuleExportExtractor.extractReturnedTableFacts(project, script)
        assertEquals(listOf("run", "version"), exports.map { it.name })
        assertEquals(script.indexOf("run()"), exports.first().declarationOffset)
    }
}
