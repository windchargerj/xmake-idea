package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.XMakeProjectAnalysis
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.project.language.XMakeInstallLayout
import io.xmake.project.language.XMakeRuntimeApiRegistration
import java.io.File

class ProjectAnalysisServiceTest : XMakeTestCase() {

    fun testRegisteredAnalysisTracksTheProjectCatalog() {
        val registered = project.service<XMakeProjectAnalysis>()
        assertTrue(registered.catalog.isRuntimeCatalogReady)

        clearApiCatalog()
        assertFalse(registered.catalog.isRuntimeCatalogReady)
        assertFalse(project.xmakeAnalysis.catalog.isRuntimeCatalogReady)

        publishXMakeApis(recordedApis())
        assertTrue(registered.catalog.isRuntimeCatalogReady)
        assertTrue(project.xmakeAnalysis.catalog.isRuntimeCatalogReady)
    }

    fun testImportedAliasResolvesToTheSameModuleAcrossProjectQueries() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {alias = "codec"})
                    codec.encode({})
                """
            )
        }.editor {
            val analysis = project.service<XMakeProjectAnalysis>()
            val receiver = identifiers("codec").single()
            val scope = ApiLookupView.SCRIPT_GLOBAL_ROOT
            val path = ModulePath("core.base.json")

            assertEquals(path, analysis.imports.findReceiverBindingFacts(xmakeFile, "codec", receiver)?.modulePath)
            val call = IdentifierResolution(identifiers("encode").single(), scope)
            val module = requireNotNull(call.memberCall).receiver as MemberReceiver.Module
            assertEquals(path, module.path)
            assertTrue(analysis.modules.completionMembers(module, scope).functions.any { it.name == "encode" })
            val symbol = project.xmakeAnalysis.names.resolve("codec", scope, xmakeFile, receiver)
            assertEquals(path, (symbol as? VisibleSymbol.ImportedModule)?.modulePath)
        }
    }

    fun testPublishingAnInstallationChangesOnlyTheCurrentCatalogLayout() {
        val apis = recordedApis {
            it.copy(
                xmakeVersion = "3.0.9",
                projectDescriptionLoaded = false,
                projectScopeKinds = listOf("xpack"),
                descriptionFiles = listOf("lib/xmake.lua"),
                platforms = listOf("fixture-platform"),
                runtimeApiRegistrations = listOf(XMakeRuntimeApiRegistration("target.add_files", "fixture", "paths")),
            )
        }
        publishXMakeApis(apis)
        val source = project.xmakeCatalogSource
        val before = source.apiCatalog()
        val policies = source.policyCatalog()
        val directory = publishInstallationWithCoreModules()
        val expected = apis.copy(
            installLayout = XMakeInstallLayout(
                programDirectory = directory.path,
                moduleDirectories = listOf(File(directory, "modules").path, File(directory, "core/sandbox/modules/import").path),
            ),
        )
        assertEquals(CatalogSnapshot.Ready(expected.toTestCatalog(), before.revision.next()), source.apiCatalog())
        assertEquals(policies, source.policyCatalog())
    }

    fun testAddingAnInstallationCannotResurrectAClearedCatalog() {
        clearApiCatalog()
        val source = project.xmakeCatalogSource
        val cleared = source.apiCatalog()
        assertTrue(cleared is CatalogSnapshot.Unavailable)
        assertThrows(IllegalStateException::class.java) { publishInstallation() }
        assertEquals(cleared, source.apiCatalog())
    }
}
