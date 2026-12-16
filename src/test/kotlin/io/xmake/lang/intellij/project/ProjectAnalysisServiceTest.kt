package io.xmake.lang.intellij.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiOrigin
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.project.language.XMakeInstallLayout
import io.xmake.project.language.XMakeRuntimeApiRegistration
import java.io.File

class ProjectAnalysisServiceTest : XMakeTestCase() {

    fun testProjectCatalogTracksClearingAndReloadingWithoutReplacingTheIndex() {
        val catalog = project.xmakeAnalysis.catalog
        assertTrue(catalog.isRuntimeCatalogReady)

        clearApiCatalog()
        assertSame(catalog, project.xmakeAnalysis.catalog)
        assertFalse(catalog.isRuntimeCatalogReady)

        publishXMakeApis(recordedApis())
        assertSame(catalog, project.xmakeAnalysis.catalog)
        assertTrue(catalog.isRuntimeCatalogReady)
    }

    fun testImportedAliasResolvesToTheSameModuleAcrossProjectQueries() {
        val moduleFile = "core/base/json.lua"
        code {
            file(moduleFile, luaModule("encode"))
            targetHook(
                body = """
                    import("core.base.json", {alias = "codec"})
                    codec.encode({})
                    codec.decode("{}")
                """
            )
        }.editor {
            val scope = ApiLookupView.SCRIPT_GLOBAL_ROOT
            val path = ModulePath("core.base.json")
            val source = projectFile(moduleFile).virtualFile

            val receiver = identifiers("codec").first()
            val symbol = VisibleSymbolResolver.resolve(receiver, scope) as VisibleSymbol.ImportedModule
            assertEquals(path, symbol.modulePath)
            assertEquals(listOf("core.base.json.encode"), symbol.binding.apis.map { it.fullName })
            val declaration = symbol.binding.memberDeclarations.single()
            assertEquals("encode", declaration.name)
            assertEquals(source, declaration.resolveDeclarationElement()?.containingFile?.virtualFile)

            val encode = IdentifierResolution(identifiers("encode").single(), scope)
            val resolved = requireNotNull(encode.resolve())
            assertEquals("core.base.json.encode", resolved.api.fullName)
            assertEquals(ApiOrigin.LUA_SOURCE, resolved.api.origin)
            assertEquals(source, resolved.declaration?.resolveDeclarationElement()?.containingFile?.virtualFile)

            assertTrue(project.xmakeAnalysis.catalog.importableModuleApis(path.value).any { it.name == "decode" })
            val decode = IdentifierResolution(identifiers("decode").single(), scope)
            val module = requireNotNull(decode.memberCall).receiver as MemberReceiver.Module
            assertEquals(path, module.path)
            assertTrue(requireNotNull(module.exactBinding).isLocal)
            assertNull(decode.resolve())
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
