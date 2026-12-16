package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.ImportLookupSubject
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.XMakeProjectAnalysis
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.project.language.XMakeInstallLayout
import java.io.File

class ImportLookupCacheViewTest : XMakeTestCase() {

    fun testMissingNameAndInheritedFunctionShareTheSameModuleRead() {
        code {
            targetHook(body = """
                import("core.base.json", {inherit = true})
                missing_name()
                encode({})
            """)
        }.editor {
            publishXMakeApis(recordedApis().copy(scriptExtensionModuleApis = listOf("core.base.json.encode")))
            val modulesRead = recordModuleApiReads()
            val missing = identifiers("missing_name").single()
            assertNull(VisibleSymbolResolver.resolve(missing))
            assertEquals(listOf("core.base.json"), modulesRead)
            val inherited = VisibleSymbolResolver.resolve(identifiers("encode").single()) as VisibleSymbol.InheritedApi
            assertEquals("core.base.json.encode", inherited.api.fullName)
            assertEquals(listOf("core.base.json"), modulesRead)
        }
    }

    fun testImportLookupsAvoidUnrelatedAndRepeatedModuleReads() {
        code {
            targetHook(
                body = """
                    import("core.base.json")
                    json.encode({})
                    json.encode({})
                    import("core.base.option")
                    option.get("mode")
                """
            )
        }.editor {
            val uses = identifiers("json")
            assertEquals(2, uses.size)
            publishXMakeApis(
                recordedApis().copy(scriptExtensionModuleApis = listOf("core.base.json.encode", "core.base.option.get"))
            )
            val modulesRead = recordModuleApiReads()
            val first = importsAt(uses.first())
            val second = importsAt(uses.last())
            val afterOptionImport = importsAt(identifiers("option").single())
            assertTrue("Building import views read module APIs for $modulesRead", modulesRead.isEmpty())

            fun ImportLookupSubject.assertOnlyJsonIsVisible() {
                visibleName("json").fromImport("core.base.json")
                    .visibleName("option").isNotVisible()
                    .visibleModule("json").exposesApis("encode")
            }

            first.assertOnlyJsonIsVisible()
            assertEquals(listOf("core.base.json"), modulesRead)

            modulesRead.clear()
            second.assertOnlyJsonIsVisible()
            first.assertOnlyJsonIsVisible()
            importsAt(uses.first()).assertOnlyJsonIsVisible()
            assertTrue("Repeated lookups read module APIs for $modulesRead", modulesRead.isEmpty())

            afterOptionImport.visibleName("option").fromImport("core.base.option")
                .visibleModule("option").exposesApis("get")
            assertEquals(listOf("core.base.option"), modulesRead)
        }
    }

    fun testInheritedCaptureUsesAParentCallableWithoutRepeatingCatalogApiReads() {
        code {
            file("modules/tools.lua", luaModule("run"))
            targetHook(body = """local task = import("modules.tools.run", {inherit = true})""")
        }.editor {
            val modulesRead = recordModuleApiReads()
            imports().visibleName("task").isCaptureOnlyFrom("modules.tools.run")
                .visibleName("_super").isNotVisible()
                .inheritsExactly()
                .importedModule("modules.tools.run").hasKind(ImportedObjectKind.CALLABLE).hasNoReceiverNames()
            assertEquals("Repeated catalog API reads", modulesRead.distinct(), modulesRead)
        }
    }

    private fun recordModuleApiReads(): MutableList<String> {
        val modulesRead = mutableListOf<String>()
        val analysis = project.xmakeAnalysis
        val recordingCatalog = object : ProjectApiCatalog by analysis.catalog {
            override fun importableModuleApis(modulePath: String) =
                analysis.catalog.importableModuleApis(modulePath).also { modulesRead += modulePath }
        }
        val recordingAnalysis = object : XMakeProjectAnalysis by analysis {
            override val catalog = recordingCatalog
        }
        project.registerOrReplaceServiceInstance(XMakeProjectAnalysis::class.java, recordingAnalysis, testRootDisposable)
        return modulesRead
    }

    fun testRepeatedQueriesRespectTheAliasAtEachUseSite() {
        code {
            file("core/base/json.lua", luaModule("encode"))
            file("core/base/option.lua", luaModule("get"))
            targetHook(
                body = """
                    import("core.base.json")
                    json.encode({})
                    import("core.base.option", {alias = "json"})
                    json.get("mode")
                """
            )
        }.editor {
            val uses = identifiers("json")
            assertEquals(2, uses.size)
            repeat(2) {
                importsAt(uses.first()).visibleName("json").fromImport("core.base.json")
                    .visibleName("option").isNotVisible()
                    .visibleModule("json").exposesApis("encode")
                importsAt(uses.last()).visibleName("json").fromImport("core.base.option")
                    .visibleName("option").isNotVisible()
                    .visibleModule("json").exposesApis("get")
            }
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
