package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString

/** A string that names something the project declares, `add_deps("core")`, refers to the call
 *  that declares it. */
class XMakeDeclaredNameReferenceTest : XMakeTestCase() {

    fun testQualifiedDependencyPrefersTheOriginalNameOverItsNamespaceRelativeNamesake() {
        val reference = referenceIn(
            """
            namespace("p")
                target("a::lib")
                target_end()
                target("app")
                    add_deps("a::l<caret>ib")
                target_end()
            namespace_end()
            target("a::lib")
            target_end()
            """,
        )
        val declaration = requireNotNull(reference.resolve())
        assertEquals("a::lib", reference.canonicalText)
        assertEquals(myFixture.file.text.lastIndexOf("\"a::lib\""), declaration.textRange.startOffset)
        assertTrue(reference.isReferenceTo(declaration))
    }

    fun testADependencyNameRefersToTheTargetThatDeclaresIt() {
        val reference = referenceIn(
            """
            target("core")
            target_end()
            target("demo")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent(),
        )

        assertEquals("core", reference.canonicalText)
        assertEquals("\"core\"", declaration(reference)?.text)
        assertEquals("target", declaringCall(reference)?.calleeName)
    }

    fun testAnOptionInTheThenBranchLeavesTheElseDependencyInTargetScope() {
        val reference = referenceIn(
            """
            target("core")
            target_end()
            option("core")
            option_end()
            target("demo")
                if flag then
                    option("feature")
                else
                    add_deps("co<caret>re")
                end
            target_end()
            """.trimIndent(),
        )

        assertEquals("\"core\"", declaration(reference)?.text)
        assertEquals("target", declaringCall(reference)?.calleeName)
    }

    fun testAnElseDependencyAfterATrueElseifDoesNotResolve() {
        configure(
            """
            target("core")
            target_end()
            target("demo")
                if flag then
                    set_kind("binary")
                elseif true then
                    set_kind("static")
                else
                    add_deps("co<caret>re")
                end
            target_end()
            """,
        )

        assertNull(referenceAtCaret())
    }

    fun testTheReferenceCoversTheNameInsideTheQuotes() {
        val reference = referenceIn(
            """
            target("core")
            target_end()
            target("demo")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent(),
        )

        assertEquals("\"core\"", reference.element.parent.text)
        assertEquals(1, reference.rangeInElement.startOffset)
        assertEquals(5, reference.rangeInElement.endOffset)
    }

    fun testADependencyNamesWhatTheScopeItIsWrittenInDeclares() {
        val reference = referenceIn(
            """
            option("fast")
            option_end()
            option("demo")
                add_deps("fa<caret>st")
            option_end()
            """.trimIndent(),
        )

        assertEquals("\"fast\"", declaration(reference)?.text)
    }

    fun testArrayDependenciesResolveInTheActiveConfigurationEvenWithTheSameName() = code {
        """
        target("core")
        option("core")
        option("feature")
            add_deps({"core"})
        target("app")
            add_deps("other", {"core", ["label"] = "core"}, {configs = {"core"}})
            add_options({"core"})
        """
    }.editor {
        val names = PsiTreeUtil.findChildrenOfType(file, LuaString::class.java)
            .filter { it.text == "\"core\"" }
            .sortedBy { it.textOffset }
        val (target, option) = names
        val (optionDep, targetDep, label, config, addedOption) = names.drop(2).map {
            file.findReferenceAt(it.textOffset + 1)
        }
        assertSame(option, optionDep?.resolve())
        assertSame(target, targetDep?.resolve())
        assertNull(label)
        assertNull(config)
        assertSame(option, addedOption?.resolve())
    }

    fun testAnOptionARuleAndAPackageNameReferToTheirDeclarations() {
        val source = """
            option("fast")
            option_end()
            rule("myrule")
            rule_end()
            package("mypkg")
            package_end()
            target("demo")
                %s
            target_end()
            """.trimIndent()

        assertEquals("option", declaringCall(referenceIn(source.format("add_options(\"fa<caret>st\")")))?.calleeName)
        assertEquals("rule", declaringCall(referenceIn(source.format("add_rules(\"my<caret>rule\")")))?.calleeName)
        assertEquals("package", declaringCall(referenceIn(source.format("add_packages(\"my<caret>pkg\")")))?.calleeName)
        assertEquals("package", declaringCall(referenceIn(source.format("add_requires(\"my<caret>pkg\")")))?.calleeName)
    }

    fun testANameDeclaredInAnIncludedFileRefersThere() {
        val declaration = declaration(referenceIn(
            code = """
                includes("sub")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("sub/xmake.lua" to "target(\"core\") target_end()"),
        ))

        assertTrue(declaration?.containingFile?.virtualFile?.path?.endsWith("sub/xmake.lua") == true)
        assertEquals("\"core\"", declaration?.text)
    }

    /** The IDE reads such a file as no xmake file, so the reference leads into the file it does read. */
    fun testANameDeclaredInAnIncludedLuaFileRefersIntoThatFile() {
        val declaration = declaration(referenceIn(
            code = """
                includes("targets.lua")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("targets.lua" to "target(\"core\") target_end()"),
        ))

        assertTrue(declaration?.containingFile?.virtualFile?.path?.endsWith("targets.lua") == true)
    }

    /** Every file an `includes` pattern matches is loaded, so each declares what the others can name. */
    fun testANameDeclaredInAWildcardIncludedFileRefersThere() {
        val declaration = declaration(referenceIn(
            code = """
                includes("src/*/xmake.lua")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("src/lib/xmake.lua" to "target(\"core\") target_end()"),
        ))

        assertTrue(declaration?.containingFile?.virtualFile?.path?.endsWith("src/lib/xmake.lua") == true)
        assertEquals("\"core\"", declaration?.text)
    }

    fun testANameDeclaredInAWildcardIncludedLuaFileRefersIntoThatFile() {
        val declaration = declaration(referenceIn(
            code = """
                includes("checks/*.lua")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("checks/one.lua" to "target(\"core\") target_end()"),
        ))

        assertTrue(declaration?.containingFile?.virtualFile?.path?.endsWith("checks/one.lua") == true)
    }

    /** An included file brings in its own includes, relative to its own directory. */
    fun testANameDeclaredBehindAPlainLuaIncludeChainRefersThere() {
        val declaration = declaration(referenceIn(
            code = """
                includes("chain.lua")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf(
                "chain.lua" to "includes(\"chain/xmake.lua\")",
                "chain/xmake.lua" to "target(\"core\") target_end()",
            ),
        ))

        assertTrue(declaration?.containingFile?.virtualFile?.path?.endsWith("chain/xmake.lua") == true)
        assertEquals("\"core\"", declaration?.text)
    }

    fun testANameDeclaredBehindATableArgumentOrAnAliasRefersThere() {
        val behindTable = declaration(referenceIn(
            code = """
                includes({"sub/xmake.lua"})
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("sub/xmake.lua" to "target(\"core\") target_end()"),
        ))
        assertEquals("\"core\"", behindTable?.text)

        val behindAlias = declaration(referenceIn(
            code = """
                add_subdirs("sub")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("sub/xmake.lua" to "target(\"core\") target_end()"),
        ))
        assertEquals("\"core\"", behindAlias?.text)
    }

    /** `add_plugindirs` loads the `xmake.lua` of each directory under the ones it names
     *  (`core/project/project.lua`, `_api_add_plugindirs`). */
    fun testANameDeclaredBehindAddPlugindirsRefersThere() {
        val behindPlugins = declaration(referenceIn(
            code = """
                add_plugindirs("plugins")
                target("demo")
                    add_deps("co<caret>re")
                target_end()
                """.trimIndent(),
            included = mapOf("plugins/alpha/xmake.lua" to "target(\"core\") target_end()"),
        ))
        assertEquals("\"core\"", behindPlugins?.text)
    }

    fun testAnUndeclaredNameIsAnUnresolvedReference() {
        val reference = referenceIn(
            """
            target("demo")
                add_deps("mi<caret>ssing")
            target_end()
            """.trimIndent(),
        )

        assertTrue(reference.isSoft)
        assertNull(reference.resolve())
    }

    // ---- a function runs in the scope of its caller ----

    fun testAHelperCalledFromAScopeNamesWhatThatScopeDeclares() {
        val source = """
            target("core")
            target_end()
            option("fast")
            option_end()
            function common()
                add_deps(%s)
            end
            %s
            """.trimIndent()
        val fromTarget = """
            target("app")
                common()
            target_end()
            """.trimIndent()
        val fromOption = """
            option("demo")
                common()
            option_end()
            """.trimIndent()

        assertEquals("target", declaringCall(referenceIn(source.format("\"co<caret>re\"", fromTarget)))?.calleeName)
        assertEquals("option", declaringCall(referenceIn(source.format("\"fa<caret>st\"", fromOption)))?.calleeName)
    }

    fun testAHelperPassedAsTheBodyOfAScopeNamesWhatThatScopeDeclares() {
        val reference = referenceIn(
            """
            target("core")
            target_end()
            function common()
                add_deps("co<caret>re")
            end
            target("app", common)
            target_end()
            """.trimIndent(),
        )

        assertEquals("target", declaringCall(reference)?.calleeName)
    }

    fun testAHelperCalledThroughAnotherHelperNamesTheScopeOfTheOutermostCaller() {
        val reference = referenceIn(
            """
            target("core")
            target_end()
            function inner()
                add_deps("co<caret>re")
            end
            function outer()
                inner()
            end
            target("app")
                outer()
            target_end()
            """.trimIndent(),
        )

        assertEquals("target", declaringCall(reference)?.calleeName)
    }

    fun testAHelperCalledOnlyFromAScriptCallbackOwnsNoReference() {
        configure(
            """
            target("core")
            target_end()
            function common()
                add_deps("co<caret>re")
            end
            target("app")
                on_load(function (target)
                    common()
                end)
            target_end()
            """.trimIndent(),
        )

        assertNull(referenceAtCaret())
    }

    fun testOnlyANameOfTheCallRefersToADeclaration() {
        configure("""set_kind("bi<caret>nary")""")

        assertNull(referenceAtCaret())
    }

    fun testACallTheDslDoesNotAnswerToOwnsNoReference() {
        configure(
            """
            local add_deps = function () end
            target("app")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent(),
        )

        assertNull(referenceAtCaret())

        configure(
            """
            target("demo")
                on_load(function (target)
                    add_deps("co<caret>re")
                end)
            target_end()
            """.trimIndent(),
        )

        assertNull(referenceAtCaret())
    }

    private var sources = 0

    /** Separate projects keep declarations from leaking between examples. */
    private fun referenceIn(code: String, included: Map<String, String> = emptyMap()): PsiReference {
        configure(code, included)
        return requireNotNull(referenceAtCaret()) { "No reference at the caret" }
    }

    private fun referenceAtCaret(): PsiReference? {
        val offset = myFixture.caretOffset
        return myFixture.file.findReferenceAt(offset) ?: myFixture.file.findReferenceAt((offset - 1).coerceAtLeast(0))
    }

    private fun configure(code: String, included: Map<String, String> = emptyMap()) {
        val root = "names/${sources++}"
        included.forEach { (path, text) -> myFixture.addFileToProject("$root/$path", text) }
        val source = myFixture.addFileToProject("$root/xmake.lua", code.trimIndent())
        myFixture.configureFromExistingVirtualFile(source.virtualFile)
    }

    private fun declaration(reference: PsiReference): PsiElement? = reference.resolve()

    private fun declaringCall(reference: PsiReference): LuaFunctionCall? =
        reference.resolve()?.let { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java) }
}
