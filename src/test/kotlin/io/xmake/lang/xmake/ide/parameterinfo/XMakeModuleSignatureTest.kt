package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.codeInsight.lookup.LookupElement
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

    fun testBuiltinModuleMemberShowsItsReflectedSignature() {
        publishXMakeApis(recordedApis { apis ->
            apis.copy(
                signatures = mapOf(
                    "io.open" to XMakeApiParamSignature(nparams = 2, params = listOf("filepath", "mode")),
                ),
            )
        })
        code { targetHook(body = """io.open(<caret>"log.txt", "w")""") }.editor {
            assertEquals(listOf("filepath", "mode"), parameterInfo())
        }
        code { targetHook(body = "io.<caret>") }.completion {
            item("open").tailTextIs("(filepath, mode)")
        }
    }

    fun testProjectExportDoesNotBorrowParameterInfoOrInlaysFromSetKind() {
        code { targetBlock(body = """set_kind(<caret>"binary")""") }.editor {
            assertEquals(listOf("kind: string"), parameterInfo())
        }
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
            assertNull(item.signatureTail())

            val target = XMakeLookupDocumentationTargetsProvider().documentationTarget(file, item, caretOffset)
            val html = (target as XMakeApiDocumentationTarget).buildHtml()
            assertTrue(html, "modules.custom.set_kind" in html)
            assertTrue(html, "Lua source" in html)
            assertFalse(html, "kind: string" in html || "xmake-docs" in html || "xmake runtime" in html)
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
        }.editor {
            importsAtCaret().inheritedApi("set_kind").isExposedAs("modules.custom.set_kind")
            completeBasic().hides("binary", "static")
        }
    }

    fun testOnlyTheInstalledDefinitionUsesReflectionForTheSameFullName() {
        publishXMakeApis(recordedApis { apis ->
            apis.copy(
                signatures = mapOf(
                    "core.base.json.encode" to XMakeApiParamSignature(nparams = 1, params = listOf("runtime_value")),
                ),
            )
        })
        val installedPath = "core/sandbox/modules/import/core/base/json.lua"
        val installation = publishInstallation(installedPath to """
            local json = {}
            function json.encode(value) end
            function json.decode(text) end
            return json
        """.trimIndent())
        val members = code {
            targetHook(body = """
                import("core.base.json")
                json.<caret>
            """)
        }
        val call = code {
            targetHook(body = """
                import("core.base.json")
                json.encode(<caret>"a")
            """)
        }
        members.completion { item("encode").tailTextIs("(runtime_value)") }
        call.editor {
            assertEquals(installation.resolve(installedPath).invariantSeparatorsPath, encodeTarget())
            assertEquals(listOf("runtime_value"), parameterInfo())
        }

        val local = myFixture.addFileToProject(
            "core/base/json.lua",
            "function encode(left, right) end\nfunction decode(text) end",
        )
        call.editor {
            assertEquals(local.virtualFile.path, encodeTarget())
            assertTrue(parameterInfo().isEmpty())
            val offset = identifiers("encode").single().textOffset
            val docs = XMakeCatalogDocumentationTargetsProvider().documentationTargets(file, offset).single()
            val html = (docs as XMakeApiDocumentationTarget).buildHtml()
            assertTrue(html, "core.base.json.encode" in html)
            assertFalse(html, "runtime_value" in html)
        }
        members.editor {
            val item = requireNotNull(myFixture.completeBasic()).single { it.lookupString == "encode" }
            assertNull(item.signatureTail())
        }
    }

    private fun LookupElement.signatureTail(): String? {
        val presentation = LookupElementPresentation()
        renderElement(presentation)
        return presentation.tailText
    }

    private fun ConfiguredCodeView.encodeTarget(): String {
        val offset = identifiers("encode").single().textOffset
        val target = requireNotNull(file.findReferenceAt(offset)?.resolve())
        return target.navigationElement.containingFile.virtualFile.path
    }

    private fun ConfiguredCodeView.parameterInfo(): List<String> {
        val context = MockCreateParameterInfoContext(editor, file)
        XMakeParameterInfoHandler().findElementForParameterInfo(context)
        return context.itemsToShow.orEmpty().map { it as String }
    }
}
