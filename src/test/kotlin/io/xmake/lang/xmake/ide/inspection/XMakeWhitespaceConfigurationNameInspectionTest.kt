package io.xmake.lang.xmake.ide.inspection

import com.intellij.codeHighlighting.HighlightDisplayLevel
import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper
import com.intellij.lang.annotation.HighlightSeverity
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.annotation.diagnostics.XMakeSemanticProblemGroup

class XMakeWhitespaceConfigurationNameInspectionTest : XMakeTestCase() {
    private lateinit var inspection: LocalInspectionToolWrapper

    override fun setUp() {
        super.setUp()
        val registration = LocalInspectionEP.LOCAL_INSPECTION.extensionList.single {
            it.shortName == "XMakeWhitespaceConfigurationName"
        }
        inspection = LocalInspectionToolWrapper(registration)
        myFixture.enableInspections(inspection.tool)
    }

    fun testRegisteredInspectionHasADescriptionAndDefaultsToAWeakWarning() {
        assertInstanceOf(inspection.tool, XMakeWhitespaceConfigurationNameInspection::class.java)
        assertEquals("Blank configuration name", inspection.displayName)
        assertEquals("XMake", inspection.groupDisplayName)
        assertTrue(inspection.isEnabledByDefault)
        assertEquals(HighlightDisplayLevel.WEAK_WARNING, inspection.defaultLevel)
        val description = inspection.loadDescription()
        assertTrue("Missing blank target example in $description", description?.contains("""target("  ")""") == true)
    }

    fun testOnlyTheSuggestionCanBeDisabled() {
        configureXMakeLua(
            """
            target()
            target_end()
            target("  ")
                set_kind("binary")
            target_end()
            target("")
                set_kind("static")
            target_end()
            set_project("demo")
            """.trimIndent()
        )
        fun checkHighlights(vararg suggestions: String) {
            val infos = myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING)
            val errors = infos.filter { it.severity == HighlightSeverity.ERROR }
            assertEquals(listOf("target() name must not be empty."), errors.map { it.description })
            val warnings = infos.filter { it.severity != HighlightSeverity.ERROR }
            assertEquals(suggestions.toList(), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
        }
        checkHighlights("\"  \"")
        myFixture.disableInspections(inspection.tool)
        checkHighlights()
    }

    fun testLoadableEmptyNamesAreOnlySuggestions() {
        configureXMakeLua(
            """
            option("")
            option_end()
            rule('')
            rule_end()
            package([[]])
            package_end()
            namespace("ns")
                target("")
                    set_kind("binary")
                target_end()
            namespace_end()
            """.trimIndent()
        )
        assertEquals(listOf("\"\"", "''", "[[]]", "\"\""), suggestions())
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.ERROR))
        myFixture.disableInspections(inspection.tool)
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING))
    }

    fun testVisibleNamesDynamicExpressionsAndEscapesAreLeftAlone() {
        configureXMakeLua(
            """
            target("app")
            target("1")
            target(" " .. "app")
            target(false or "app")
            target(1 .. "app")
            target("\t")
            target([[\t]])
            target_end()
            option('  ')
            option_end()
            rule([=[
              ]=])
            rule_end()
            package(" ")
            package_end()
            """.trimIndent()
        )
        assertEquals(listOf("'  '", "[=[\n  ]=]", "\" \""), suggestions())
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.ERROR))
    }

    fun testOnlyDirectDescriptionEntriesAreInspected() {
        configureXMakeLua(
            """
            target(" ")
            on_load(function()
                target("  ")
            end)
            target_end()
            obj.target("  ")
            obj:target("  ")
            local function target(name) end
            target("  ")
            """.trimIndent()
        )
        assertEquals(listOf("\" \""), suggestions())
    }

    fun testIncludedLuaDefinitionShadowsTheBuiltin() {
        myFixture.addFileToProject("defs/xmake.lua", "function target(name) end")
        configureXMakeLua("includes('defs')\ntarget('  ')")
        assertEmpty(suggestions())
    }

    fun testBuiltinOnOnlyOneLoadIsNotEnough() {
        val shared = myFixture.addFileToProject("shared/xmake.lua", "target('  ')")
        configureXMakeLua("includes('shared')\nfunction target(name) end\nincludes('shared')")
        myFixture.openFileInEditor(shared.virtualFile)
        assertEmpty(suggestions())
    }

    fun testEmptyTargetWithAndWithoutANamespaceOnDifferentLoadsIsUncertain() {
        val shared = myFixture.addFileToProject("shared/xmake.lua", "target('')\ntarget_end()")
        configureXMakeLua("includes('shared')\nnamespace('ns')\nincludes('shared')\nnamespace_end()")
        myFixture.openFileInEditor(shared.virtualFile)
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING))
    }

    fun testTypingAnArgumentListDoesNotAddNameDiagnostics() {
        for (source in listOf("target(", "target('  '", "target(''", "target(,")) {
            configureXMakeLua(source)
            val infos = myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING)
            assertTrue(source, infos.none { it.problemGroup?.problemName == XMakeSemanticProblemGroup.NAME })
            assertTrue(source, infos.none { it.inspectionToolId == inspection.shortName })
            assertTrue(source, infos.none { it.description?.contains("requires a name") == true })
        }
    }

    fun testTargetRootRecoveryAndWhitespaceNamesKeepTargetCompletions() {
        for (entry in listOf("target()", "target('')", "target('  ')")) {
            code { "$entry\n<caret>\ntarget_end()" }.completion {
                shows("set_kind", "target_end")
                hides("set_project", "namespace_end")
            }
        }
    }

    private fun suggestions(): List<String> = myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING)
        .filter { it.inspectionToolId == inspection.shortName }
        .sortedBy { it.startOffset }
        .map { myFixture.file.text.substring(it.startOffset, it.endOffset) }
}
