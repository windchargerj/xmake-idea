package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class LocalModulePsiExportScannerTest : XMakeTestCase() {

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
                """.trimIndent(),
                project,
            ),
        )

        val extraction = requireNotNull(LocalModulePsiExportScanner.scan(file, emptySet()))

        assertEquals(setOf("decode", "null"), extraction.tableMemberDeclarations.map { it.name }.toSet())
    }
}
