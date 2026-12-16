package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.testFramework.utils.parameterInfo.MockCreateParameterInfoContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.test.dsl.ConfiguredCodeView
import io.xmake.lang.xmake.ide.documentation.XMakeApiDocumentationTarget
import io.xmake.lang.xmake.ide.documentation.XMakeCatalogDocumentationTargetsProvider
import io.xmake.lang.xmake.ide.documentation.XMakeLookupDocumentationTargetsProvider
import io.xmake.project.language.XMakeApiParamSignature

/** A module's exports can share a short name or even a full name with an Xmake API. */
class XMakeModuleSignatureTest : XMakeTestCase() {
    private fun customModule(expression: String) = code {
        file("modules/custom.lua", "function set_kind(left, right) end\nfunction other() end")
        targetHook(body = """local custom = import("modules.custom")
            $expression""")
    }

    fun testProjectExportDoesNotBorrowParameterInfoOrInlaysFromSetKind() {
        customModule("""custom.set_kind(<caret>"a", "b")""").editor {
            val name = identifiers("set_kind").single()
            val target = requireNotNull(file.findReferenceAt(name.textOffset)?.resolve())
            assertEquals(projectFile("modules/custom.lua").virtualFile, target.navigationElement.containingFile.virtualFile)
            assertTrue(parameterInfo().isEmpty())
            val call = name.parent as LuaFunctionCall
            assertTrue(XMakeParameterNameHintsProvider().getParameterHints(call, file).isEmpty())
        }
    }

    fun testCompletionAndQuickDocumentationDoNotDescribeTheBuiltin() {
        customModule("custom.<caret>").editor {
            val item = requireNotNull(myFixture.completeBasic()).single { it.lookupString == "set_kind" }
            val presentation = LookupElementPresentation()
            item.renderElement(presentation)
            assertNull(presentation.tailText)

            val target = XMakeLookupDocumentationTargetsProvider().documentationTarget(file, item, caretOffset)
            val html = (target as XMakeApiDocumentationTarget).buildHtml()
            assertTrue(html, "modules.custom.set_kind" in html)
            assertFalse(html, "kind: string" in html || "Set target kind" in html || "xmake runtime" in html)
        }
    }

    fun testInheritedProjectFunctionDoesNotOfferTargetKinds() {
        publishRuntimeApiTypes("target.set_kind" to "values")
        code { targetBlock(body = """set_kind("<caret>")""") }.completion {
            shows("binary", "static")
        }
        code {
            file("modules/custom.lua", "function set_kind(left, right) end")
            targetHook(body = """
                import("modules.custom", {inherit = true})
                set_kind("<caret>")
            """)
        }.completion {
            hides("binary", "static")
        }
    }

    fun testOnlyTheInstalledDefinitionUsesReflectionForTheSameFullName() {
        publishXMakeApis(recordedApis { apis ->
            apis.copy(
                scriptExtensionModuleApis = apis.scriptExtensionModuleApis + "vendor.tools.convert",
                signatures = mapOf(
                    "vendor.tools.convert" to XMakeApiParamSignature(nparams = 1, params = listOf("runtime_value")),
                ),
            )
        })
        val installation = publishInstallation("modules/vendor/tools.lua" to "function convert(value) end")
        val call = code {
            targetHook(body = """
                import("vendor.tools")
                tools.convert(<caret>"a")
            """)
        }
        call.editor {
            assertEquals(installation.resolve("modules/vendor/tools.lua").invariantSeparatorsPath, convertTarget())
            assertEquals(listOf("runtime_value"), parameterInfo())
        }

        val local = myFixture.addFileToProject("vendor/tools.lua", "function convert(left, right) end")
        call.editor {
            assertEquals(local.virtualFile.path, convertTarget())
            assertTrue(parameterInfo().isEmpty())
            val offset = identifiers("convert").single().textOffset
            val docs = XMakeCatalogDocumentationTargetsProvider().documentationTargets(file, offset).single()
            val html = (docs as XMakeApiDocumentationTarget).buildHtml()
            assertTrue(html, "vendor.tools.convert" in html)
            assertFalse(html, "runtime_value" in html)
        }
    }

    private fun ConfiguredCodeView.convertTarget(): String {
        val offset = identifiers("convert").single().textOffset
        val target = requireNotNull(file.findReferenceAt(offset)?.resolve())
        return target.navigationElement.containingFile.virtualFile.path
    }

    private fun ConfiguredCodeView.parameterInfo(): List<String> {
        val context = MockCreateParameterInfoContext(editor, file)
        XMakeParameterInfoHandler().findElementForParameterInfo(context)
        return context.itemsToShow.orEmpty().map { it as String }
    }
}
