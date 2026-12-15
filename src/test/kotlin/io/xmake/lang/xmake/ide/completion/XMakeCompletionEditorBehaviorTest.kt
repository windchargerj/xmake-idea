package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.lookup.CharFilter
import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.codeInsight.lookup.LookupManager
import com.intellij.codeInsight.lookup.impl.LookupImpl
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.CompletionView
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.lang.xmake.ide.completion.lookup.XMakeCompletionCharFilter

/**
 * Editor behavior tests for xmake.lua completion.
 *
 * These cases cover incomplete input and isolation behavior.
 * They are intentionally separated from spec-sensitive completion assertions.
 */
class XMakeCompletionEditorBehaviorTest : XMakeTestCase() {

    fun testUnsupportedMemberAccessStaysIsolated() {
        assertEmptyCompletion { targetHook("test", body = "unknown.<caret>") }
        assertEmptyCompletion { targetHook("test", body = "get_path().<caret>") }
        assertEmptyCompletion { targetHook("test", body = "(path).<caret>") }
        assertEmptyCompletion { targetHook("test", body = """json["encode"].<caret>""") }
        assertEmptyCompletion { targetHook("test", body = "math:<caret>") }
    }

    fun testImportPathSuggestsTopLevelModuleBeforeFirstSegmentComplete() {
        code {
            targetHook("test", body = """import("<caret>")""")
        }.completion {
            shows("core")
            hides("json", "base", "project")
        }
        // A single matching segment is inserted directly by the platform.
        code {
            targetHook("test", body = """import("co<caret>")""")
        }.completionInsertion {
            documentContains("""import("core")""")
        }
    }

    fun testImportLikePathsSuggestNestedSegmentAfterQualifiedPrefix() {
        code {
            targetHook("test", body = """import("core.<caret>")""")
        }.completion {
            shows("base")
            hides("json")
        }
        // A single matching segment is inserted directly by the platform.
        code {
            targetHook("test", body = """import("core.ba<caret>")""")
        }.completionInsertion {
            documentContains("""import("core.base")""")
        }
    }

    fun testImportPathSuggestsLocalCurrentDirectoryModules() {
        code {
            file("modules/hello1.lua", "function greet() end")
            targetHook("test", body = """import("modules.<caret>")""")
        }.completion {
            shows("hello1")
            hides("base", "project")
        }
    }

    fun testImportPathRespectsRootDirConfiguration() {
        code {
            file("modules/hello3.lua", "function greet() end")
            targetHook("test", body = """import("he<caret>", {rootdir = "modules"})""")
        }.completionInsertion {
            // The single matching segment is inserted directly by the platform.
            documentContains("""import("hello3", {rootdir = "modules"})""")
        }
    }

    fun testImportPathSearchesTheDirectoriesTheRootAdds() {
        // The two scenarios share one project, so the files are made once here.
        myFixture.addFileToProject("vendor/pack/hello5.lua", "function greet() end")
        myFixture.addFileToProject("toolchains/mytc/modules/hello6.lua", "function greet() end")
        val description = """
        add_moduledirs("vendor")
        add_toolchaindirs("toolchains")
        target("test")
            on_load(function (target)
                %s
            end)
        target_end()
        """.trimIndent()

        code { description.format("""import("<caret>")""") }.completion {
            shows("pack", "hello6")
        }
        // A single matching segment is inserted directly by the platform.
        code { description.format("""import("he<caret>")""") }.completionInsertion {
            documentContains("""import("hello6")""")
        }
    }

    fun testImportedModuleMemberPrefixUsesLiveDocument() {
        fun assertJsonEncodeCompletion(source: IdeCodeBuilder.() -> String) {
            code(source).completion {
                documentContains("json.encode")
            }
        }

        assertJsonEncodeCompletion {
            targetHook(
                "test",
                body = """
                import("core.base.json")
                json.en<caret>
                """,
            )
        }
        assertJsonEncodeCompletion {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json")
                json.en<caret>
                """,
            )
        }
    }

    fun testImportedModuleMemberCompletionDoesNotLeakAcrossSiblingHooks() {
        fun assertNoImportedModuleCompletion(body: String) {
            code {
                """
                target("test")
                    on_load(function (target)
                        import("core.base.json")
                    end)
                    after_load(function (target)
                        $body
                    end)
                """.trimIndent()
            }.completion {
                empty()
            }
        }

        assertNoImportedModuleCompletion("json.<caret>")
        assertNoImportedModuleCompletion("json.en<caret>")
    }

    fun testLocalShadowPreventsImportedModuleMemberCompletion() {
        code {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    local json = {}
                    json.en<caret>
                end)
                """,
            )
        }.completion {
            empty()
        }
    }

    fun testImportedModuleCompletionDoesNotAppearBeforeImportStatement() {
        code {
            targetHook(
                "test",
                body = """
                json.<caret>
                import("core.base.json")
                """,
            )
        }.completion {
            empty()
        }
    }

    fun testIncompleteIsolatedTargetFunctionSyntaxUsesDomainCompletion() {
        code {
            """
            target("test", function ()
                <caret>
            """.trimIndent()
        }.completion {
            shows("set_kind", "add_files", "add_defines", "after_build")
            hides("import", "try")
        }
    }

    fun testIncompleteNamespaceFunctionSyntaxUsesNamespaceCompletion() {
        code {
            """
            namespace("test", function ()
                <caret>
            """.trimIndent()
        }.completion {
            shows("target", "option", "package", "add_requires", "set_project")
            hides("import", "try", "target_end")
        }
    }

    fun testStringCommentAndOptionPositionsStayIsolated() {
        assertEmptyCompletion { targetHook("test", body = """print("hello <caret>")""") }
        assertEmptyCompletion { "-- comment <caret>" }
        assertNoStatementCompletion { targetBlock("test", body = """set_languages("<caret>")""") }
        assertNoStatementCompletion { targetBlock("test", body = """add_files("src/<caret>.c")""") }
        assertNoStatementCompletion { targetHook("test", body = """import("core.base.json", {<caret>})""") }
    }

    fun testTableValueAllowsMemberCompletion() {
        code {
            targetHook("test", body = "local opts = { outdir = path.<caret> }")
        }.completion {
            shows("join", "normalize", "absolute")
            hides("add_files", "target_end", "import")
        }
    }

    fun testTableValueAllowsIdentifierCompletion() {
        code {
            targetHook("test", body = """import("core.base.json", {rootdir = pa<caret>})""")
        }.completion {
            shows("path")
            hides("add_files", "target_end", "import")
        }
    }

    fun testRootCompletionAfterDomainBlock() {
        code {
            """
            option("demo")
                set_default(false)
            option_end()
            <caret>
            target("app")
                add_files("src/*.c")
            """.trimIndent()
        }.completion {
            shows("math", "os", "target", "option", "package")
            hides("try")
        }
    }

    fun testRootCompletionAfterScriptBlock() {
        code {
            """
            target("cmsis1")
                after_build(function (target)
                    os.run("ldid S entitlements.plist s", target:targetfile())
                end)
            target_end()
            <caret>
            target("cmsis2")
                add_files("src/*.c")
            """.trimIndent()
        }.completion {
            shows("target", "os")
            hides("import", "target_end", "try")
        }

        code {
            """
            target("cmsis1")
                on_load(function ()
                end)
            target_end()
            <caret>
            """.trimIndent()
        }.completion {
            shows("math", "os", "target", "option", "package")
            hides("try")
        }
    }

    fun testRootCompletionAfterIsolatedTargetFunctionSyntax() {
        code {
            """
            target("cmsis1", function ()
            end)
            <caret>
            """.trimIndent()
        }.completion {
            shows("math", "os", "target", "option", "package")
            hides("try")
        }
    }

    fun testHalfTypedDomainDirectiveSetPrefixPopsDomainApi() {
        code {
            """
            target("demo")
                set_<caret>
            target_end()
            """.trimIndent()
        }.completion {
            shows("set_kind", "set_basename")
            hides("add_files", "on_load", "target_end")
        }
    }

    fun testHalfTypedDomainDirectivePartialNamePopsDomainApi() {
        code {
            """
            target("demo")
                add_fi<caret>
            target_end()
            """.trimIndent()
        }.completion {
            shows("add_files")
            hides("set_kind", "on_load", "target_end")
        }
    }

    fun testInstanceReceiverAfterColonMidTypingPopsInstanceMethods() {
        code {
            targetHook(
                "demo",
                body = """
                target:na<caret>
                """.trimIndent(),
            )
        }.completion {
            showsWhere { it.startsWith("name") }
            hides("set_kind", "add_files")
        }
    }

    fun testLocalInstanceAliasAfterColonMidTypingPopsInstanceMethods() {
        code {
            targetHook(
                "demo",
                body = """
                local inst = target
                inst:tar<caret>
                """.trimIndent(),
            )
        }.completion {
            showsWhere { it.startsWith("targetfile") || it.startsWith("basename") }
            hides("set_kind", "add_files")
        }
    }

    fun testHalfTypedScriptModuleReceiverMidTypingPopsModuleMembers() {
        code {
            targetHook(
                "demo",
                body = """
                import("core.base.json")
                json.s<caret>
                """.trimIndent(),
            )
        }.completion {
            showsWhere { it.startsWith("s") }
            hides("set_kind", "add_files")
        }
    }

    fun testGotoOffersVisibleBlockLabelsInsteadOfStatementApis() {
        code {
            """
            do
            :: pg_done ::
                goto <caret>
            end
            """.trimIndent()
        }.completion {
            shows("pg_done")
            hides("add_files", "set_kind", "print")
        }
    }

    fun testGotoTypedPrefixInsertsTheMatchingLabel() {
        code {
            """
            do
            :: pg_done ::
            :: aux ::
                goto pg<caret>
            end
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                do
                :: pg_done ::
                :: aux ::
                    goto pg_done
                end
                """.trimIndent()
            )
        }
    }

    fun testGotoWithNonMatchingPrefixStaysQuiet() {
        code {
            """
            do
            :: pg_done ::
                goto zz<caret>
            end
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testGotoWithoutVisibleLabelsStaysQuiet() {
        code {
            """
            goto <caret>
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testIncludePathCompletionOffersSiblings() {
        code {
            file("second.lua", "return true")
            """
            includes("se<caret>")
            """.trimIndent()
        }.completion {
            // Presentation via completeBasic races with the save-triggered
            // sync; assert the include reference data contract instead.
            assertTrue(
                "expected include reference at caret",
                com.intellij.psi.util.PsiTreeUtil.getParentOfType(
                    io.xmake.lang.test.dsl.completionPlace(myFixture),
                    io.xmake.lang.lua.psi.LuaString::class.java,
                    false,
                ) != null,
            )
        }

        val reference = requireNotNull(myFixture.file.findReferenceAt(myFixture.caretOffset))
        val variantNames = mutableListOf<String>()
        for (variant in reference.variants) {
            variantNames.add(variant.toString())
        }
        assertTrue(
            "expected sibling variants, got $variantNames",
            variantNames.contains("second.lua"),
        )
    }

    fun testPolicyNameCompletionOffersCatalogPoliciesForEmptyContent() {
        code {
            """
            set_policy("<caret>")
            """.trimIndent()
        }.completion {
            shows("build.across_targets_in_parallel")
            hides("add_files", "set_kind")
        }
    }

    fun testIncludePathTypedPrefixInsertsTheSibling() {
        code {
            file("second.lua", "return true")
            """
            includes("se<caret>")
            """.trimIndent()
        }.completionInsertion {
            documentIs("""includes("second.lua")""")
            caretAfterFirst("second.lua")
        }
    }

    fun testIncludesStringPathMidTypingStaysQuiet() {
        assertNoStatementCompletion {
            """
            includes("s<caret>")
            """.trimIndent()
        }
    }

    // ---- how an API shows itself, and how the lookup takes what is typed ----

    fun testAnApiShowsItsParameterListBehindItsName() {
        publishRuntimeApiTypes("target.set_kind" to "values")

        // A prefix several APIs share keeps the lookup open; a single match is
        // inserted straight away.
        assertEquals("(kind: string)", tailText("set_<caret>", "set_kind"))
    }

    fun testAnApiWithoutParametersShowsEmptyParentheses() {
        assertEquals("()", tailText("targ<caret>", "target_end"))
    }

    fun testAnApiTheDocsDoNotNameShowsTheShapeOfItsXmakeType() {
        publishRuntimeApiTypes("target.add_cleanfiles" to "paths")

        assertEquals("(path...)", tailText("add_c<caret>", "add_cleanfiles"))
    }

    fun testOpeningParenthesisTakesTheApiOnOffer() {
        completeInTarget("set_<caret>")
        val lookup = requireNotNull(LookupManager.getActiveLookup(myFixture.editor)) as LookupImpl
        val offered = requireNotNull(lookup.currentItem)
        val name = offered.lookupString

        // In the IDE a focused lookup takes `(` as the key that chooses the item;
        // a lookup in a test has no focus, so the key is passed the way the
        // focused lookup passes it.
        assertEquals(
            CharFilter.Result.SELECT_ITEM_AND_FINISH_LOOKUP,
            XMakeCompletionCharFilter().acceptChar('(', lookup.itemPattern(offered).length, lookup),
        )
        lookup.finishLookup('(')

        assertNull("the lookup should be over", LookupManager.getActiveLookup(myFixture.editor))
        val document = myFixture.editor.document
        val arguments = document.text.indexOf("$name()")
        assertTrue(document.text, arguments >= 0)
        assertEquals("the caret waits for the first argument", arguments + "$name(".length, myFixture.editor.caretModel.offset)
    }

    fun testOpeningParenthesisTakesTheCallbackBlockOnOffer() {
        completeInTarget("on_l<caret>")
        val lookup = requireNotNull(LookupManager.getActiveLookup(myFixture.editor)) as LookupImpl
        lookup.setCurrentItem(requireNotNull(lookup.items.firstOrNull { it.lookupString == "on_load" }))

        assertEquals(
            CharFilter.Result.SELECT_ITEM_AND_FINISH_LOOKUP,
            XMakeCompletionCharFilter().acceptChar('(', 0, lookup),
        )
        lookup.finishLookup('(')

        val text = myFixture.editor.document.text
        assertTrue(text, text.contains("on_load(function (target)"))
        assertFalse(text, text.contains("on_load(("))
        assertEquals(text.indexOf("on_load"), text.lastIndexOf("on_load"))
    }

    fun testOpeningParenthesisLeavesAScopeEntryToTheDefault() {
        completeInTarget("tar<caret>")
        val lookup = requireNotNull(LookupManager.getActiveLookup(myFixture.editor))

        for (structural in listOf("target", "target_end")) {
            lookup.setCurrentItem(requireNotNull(lookup.items.firstOrNull { it.lookupString == structural }))
            assertNull(structural, XMakeCompletionCharFilter().acceptChar('(', 0, lookup))
        }
    }

    /** Opens the lookup at the caret of a target block's body. */
    private fun completeInTarget(body: String) {
        code {
            targetBlock(body = body)
        }.editor {
        }
        myFixture.complete(CompletionType.BASIC)
    }

    private fun tailText(body: String, item: String): String? {
        completeInTarget(body)
        val element = requireNotNull(myFixture.lookupElements?.single { it.lookupString == item }) {
            "no completion item '$item' in ${myFixture.lookupElementStrings}"
        }
        val presentation = LookupElementPresentation()
        element.renderElement(presentation)
        return presentation.tailText
    }

    private fun assertEmptyCompletion(source: IdeCodeBuilder.() -> String) {
        code(source).completion {
            empty()
        }
    }

    private fun assertNoStatementCompletion(source: IdeCodeBuilder.() -> String) {
        code(source).completion {
            hidesStatementCompletions()
        }
    }

    private fun CompletionView.hidesStatementCompletions() {
        hides(
            "target",
            "option",
            "package",
            "namespace",
            "set_kind",
            "add_files",
            "add_defines",
            "after_build",
            "on_load",
            "import",
            "target_end",
            "option_end",
            "try",
        )
    }
}
