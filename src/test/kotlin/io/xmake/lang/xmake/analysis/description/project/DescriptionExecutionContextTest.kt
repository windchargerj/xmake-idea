package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey

class DescriptionExecutionContextTest : XMakeTestCase() {

    fun testDependencyUsesTheCallingTargetEvenWhenTheHelperWasLoadedInsideANamespace() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function wire() add_deps('lib') end")
        val root = configureXMakeLua(
            """
            namespace("p")
                includes("defs")
                target("lib")
                target_end()
                target("app")
                wire()
            """.trimIndent(),
        )
        val use = strings(defs).single()
        assertSame(strings(root).single { it.text == "\"lib\"" }, XMakeDeclarations.navigationTarget(project, use))
    }

    fun testGlobalDependencyTakesPriorityOverTheCallingNamespace() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function wire() add_deps('lib') end")
        val root = configureXMakeLua(
            """
            target("lib")
            target_end()
            includes("defs")
            namespace("p")
                target("lib")
                target("app")
                wire()
            namespace_end()
            """.trimIndent(),
        )
        val global = strings(root).filter { it.text == "\"lib\"" }.minBy { it.textOffset }
        assertSame(global, XMakeDeclarations.navigationTarget(project, strings(defs).single()))
    }

    fun testEachCallUsesItsOwnNamespaceAndAmbiguousUsesDoNotNavigate() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function wire() add_deps('lib') end")
        val root = configureXMakeLua(
            """
            namespace("p")
                includes("defs")
                target("lib")
                target("app")
                wire()
            namespace_end()
            namespace("q")
                target("lib")
                target("app")
                wire()
            namespace_end()
            """.trimIndent(),
        )
        val use = strings(defs).single()
        assertNull(XMakeDeclarations.navigationTarget(project, use))
        assertEquals(
            setOf(DeclarationKey("target", listOf("p"), "lib"), DeclarationKey("target", listOf("q"), "lib")),
            XMakeDeclarations.resolvedReferences(root).filter { it.string === use }.map { it.key }.toSet(),
        )
    }

    fun testNestedHelpersLoadFromTheCallingDirectoryAndKeepBothNamespaces() {
        val defs = myFixture.addFileToProject(
            "defs/xmake.lua",
            """
            local function load() includes("lib") end
            function install() load() end
            """.trimIndent(),
        )
        myFixture.addFileToProject("defs/lib/xmake.lua", "target('wrong')")
        val lib = myFixture.addFileToProject("lib/xmake.lua", "target('core') target_end()")
        val root = configureXMakeLua(
            """
            includes("defs")
            namespace("a")
                install()
            namespace_end()
            namespace("b")
                install()
            namespace_end()
            target("app")
            add_deps("a::core", "b::core")
            """.trimIndent(),
        )
        assertEquals(listOf("app", "core"), XMakeDeclarations.shortNames(root, "target"))
        val uses = strings(root).filter { it.text.contains("::core") }
        assertEquals(2, uses.size)
        for (use in uses) assertSame(strings(lib).single(), XMakeDeclarations.navigationTarget(project, use))
        val include = PsiTreeUtil.findChildrenOfType(defs, LuaFunctionCall::class.java).single { it.calleeName == "includes" }
        assertEquals(listOf(lib.virtualFile), IncludePathResolver.resolve(include, defs.virtualFile)?.single()?.files)
    }

    fun testSameSpellingAtTwoNamespaceLevelsIsPreserved() {
        myFixture.addFileToProject("defs/xmake.lua", "function install() namespace('p') target('core') namespace_end() end")
        val root = configureXMakeLua("namespace('p')\nincludes('defs')\ninstall()\nnamespace_end()")
        assertEquals(listOf(DeclarationKey("target", listOf("p", "p"), "core")), XMakeDeclarations.keys(root))
    }

    fun testOneFunctionIncludesTheSameFileUnderTwoNamespaces() {
        myFixture.addFileToProject("lib/xmake.lua", "target('core') target_end()")
        val file = configureXMakeLua(
            """
            local function load() includes("lib") end
            namespace("a")
            load()
            namespace_end()
            namespace("b")
            load()
            namespace_end()
            """.trimIndent(),
        )
        assertEquals(
            listOf(DeclarationKey("target", listOf("a"), "core"), DeclarationKey("target", listOf("b"), "core")),
            XMakeDeclarations.keys(file),
        )
    }

    fun testOneInvocationClosesItsOptionAndTheNextKeepsItOpen() {
        val file = configureXMakeLua(
            """
            option("dep")
            option_end()
            target("dep")
            target_end()
            local function configure()
                option("f", body)
                add_deps("dep")
            end
            function body() end
            configure()
            body = {"item"}
            configure()
            """.trimIndent(),
        )
        val use = strings(file).filter { it.text == "\"dep\"" }.maxBy { it.textOffset }
        val references = XMakeDeclarations.resolvedReferences(file).filter { it.string === use }
        assertEquals(setOf("target", "option"), references.map { it.key.kind }.toSet())
        assertNull(XMakeDeclarations.navigationTarget(project, use))
    }

    fun testDirectoryAdditionsUseTheCallerOfTheIncludedFunction() {
        myFixture.addFileToProject("defs/xmake.lua", "function register() add_moduledirs('modules') end")
        myFixture.addFileToProject("defs/modules/wrong.lua", "return {}")
        val module = myFixture.addFileToProject("modules/right.lua", "return {}")
        val root = configureXMakeLua("includes('defs')\nregister()")
        assertEquals(listOf(module.virtualFile.parent), requireNotNull(DescriptionModel.forPlace(root)).moduleDirectories)
    }

    private fun strings(file: PsiFile): List<LuaString> = PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).toList()
}
