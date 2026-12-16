package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeInstallLayout
import java.io.File

/**
 * Cache and anchor-mapped view coverage for the import lookup view surface.
 */
class ImportLookupCacheViewTest : XMakeTestCase() {

    /** Every view a file reads hangs off the entry cached for the file, so the bindings its
     *  declarations resolve to are resolved once, wherever a place reads them again. */
    fun testBindingsResolveOnceForEveryViewTheFileReads() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val identifiers = identifiers("json")
            assertEquals(2, identifiers.size)
            val entry = FileImportCache.forFile(xmakeFile)
            val first = importsAt(identifiers.first())
            val second = importsAt(identifiers.last())
            assertEquals(0, entry.resolvedBindingDeclarations())

            first.visibleName("json").fromImport("core.base.json")
            assertEquals(1, entry.resolvedBindingDeclarations())
            second.visibleName("json").fromImport("core.base.json")
            assertSame(entry, FileImportCache.forFile(xmakeFile))
            assertEquals(1, entry.resolvedBindingDeclarations())
        }
    }

    fun testRepeatedQueriesAtOneUseSiteShareTheReceiverIndex() {
        code {
            targetHook(
                body = """
                    import("core.base.json")
                    json.encode({})
                    import("core.base.option", {alias = "json"})
                    json.showmenu()
                """
            )
        }.editor {
            val entry = FileImportCache.forFile(xmakeFile)
            val uses = identifiers("json")
            val first = entry.importsAt(uses.first())
            assertEquals("core.base.json", first.resolveReceiverModule("json")?.modulePathText)
            assertSame(first, entry.importsAt(uses.first()))
            val second = entry.importsAt(uses.last())
            assertEquals("core.base.option", second.resolveReceiverModule("json")?.modulePathText)
            assertSame(second, entry.importsAt(uses.last()))
            assertEquals("core.base.json", entry.importsAt(uses.first()).resolveReceiverModule("json")?.modulePathText)
        }
    }

    fun testImportOnlyReachesUsesAfterItsDeclarationInTheSameHook() {
        code {
            targetHook(
                body = """
                    json.encode({})
                    import("core.base.json")
                    json.encode({})
                """
            )
        }.editor {
            val uses = identifiers("json")
            assertEquals(2, uses.size)
            importsAt(uses.first()).visibleName("json").isNotVisible()
            importsAt(uses.last()).visibleName("json").fromImport("core.base.json")
        }
    }

    fun testImportLookupViewAtPlaceIsScopedToCurrentScriptDomain() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
                on_config(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val identifiers = identifiers("json")
            val loadJson = identifiers.first()
            val configJson = identifiers.last()

            importsAt(loadJson).visibleName("json").fromImport("core.base.json")
            importsAt(configJson).visibleName("json").isNotVisible()
        }
    }

    fun testImportLookupViewAtMemberAccessCaretUsesCurrentScriptDomain() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                end)
                on_config(function (target)
                    json.<caret>
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testNestedBlockSeesOuterImportWithinSameHook() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    if true then
                        json.encode({})
                    end
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val identifier = identifiers("json").first()
            importsAt(identifier).visibleName("json").fromImport("core.base.json")
        }
    }

    fun testNestedFunctionSeesOuterImportButOuterScopeDoesNotSeeNestedFunctionImport() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    local function inner()
                        json.encode({})
                        import("core.base.option")
                    end
                    json.encode({})
                    option.showmenu()
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val identifiers = identifiers("json", "option")
            val nestedJson = identifiers.first { it.text == "json" }
            val outerOption = identifiers.first { it.text == "option" }

            importsAt(nestedJson).visibleName("json").fromImport("core.base.json")
            importsAt(outerOption).visibleName("option").isNotVisible()
        }
    }

    fun testImportLookupCacheInvalidatesAfterFileEdit() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            imports().visibleName("json").fromImport("core.base.json")

            WriteCommandAction.runWriteCommandAction(project) {
                editor.document.setText(
                    """
                    target("demo")
                        on_load(function (target)
                            import("core.base.option")
                            option.showmenu()
                        end)
                    target_end()
                    """.trimIndent()
                )
            }
            PsiDocumentManager.getInstance(project).commitDocument(editor.document)

            imports()
                .visibleName("json").isNotVisible()
                .visibleName("option").fromImport("core.base.option")
        }
    }

    fun testImportLookupCacheInvalidatesAfterLocalModuleFileCreated() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("modules.live_created")
                end)
            target_end()
            """.trimIndent()
        }.editor {
            imports().visibleName("live_created").isNotVisible()

            addLuaModule("modules/live_created.lua", "greet")

            imports().visibleName("live_created").fromImport("modules.live_created")
                .visibleModule("live_created").exposesApis("greet")
        }
    }

    fun testImportedModuleFileEditInvalidatesExports() {
        code {
            file("modules/live.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("modules.live")
                end)
            target_end()
            """.trimIndent()
        }.editor {
            imports().visibleModule("live").exposesApis("greet")

            val moduleFile = projectFile("modules/live.lua")
            val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(moduleFile))
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(
                    """
                    function wave()
                    end
                    """.trimIndent()
                )
            }
            PsiDocumentManager.getInstance(project).commitDocument(document)

            imports().visibleModule("live").exposesApis("wave")
        }
    }

    fun testImportedModuleExportsRefreshAfterApiReload() {
        val installation = publishInstallationWithCoreModules()

        code {
            targetHook(
                body = """
                    import("core.base.json")
                    json.encode({})
                """
            )
        }.editor {
            imports().visibleModule("json")
                .exposesApis("decode", "encode", "is_marked_as_array", "loadfile", "mark_as_array", "savefile")

            publishXMakeApis(
                recordedApis().copy(
                    installLayout = XMakeInstallLayout(
                        programDirectory = installation.path,
                        moduleDirectories = listOf("modules", "core/sandbox/modules/import")
                            .map { File(installation, it).path },
                    ),
                    scriptExtensionModuleApis = listOf("core.base.json.reencoded"),
                )
            )

            imports().visibleModule("json").exposesApis("reencoded")
        }
    }

    fun testResolvesRootDirLocalModuleFromMemberAccessCaretPosition() {
        code {
            file("modules/hello3.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("hello3", {rootdir = "modules"})
                    hello3.<caret>
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("hello3").fromImport("hello3")
            visibleModule("hello3").exposesApis("greet")
        }
    }
}
