package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.project.language.XMakeInstallLayout
import io.xmake.project.language.XMakeRuntimeApiRegistration
import java.io.File
import org.junit.Assert.assertThrows

class XMakeApiServiceTest : XMakeTestCase() {

    fun testTheAnalysisOfAProjectIsTheOneServiceRegisteredForIt() {
        val registered = project.service<XMakeProjectSemantics>()

        assertSame(registered, project.xmakeApi)
        assertTrue(registered is XMakeApi)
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
        assertSame(policies, source.policyCatalog())
    }

    fun testAddingAnInstallationCannotResurrectAClearedCatalog() {
        clearApiCatalog()
        val source = project.xmakeCatalogSource
        val cleared = source.apiCatalog()
        assertTrue(cleared is CatalogSnapshot.Unavailable)
        assertThrows(IllegalStateException::class.java) { publishInstallation() }
        assertSame(cleared, source.apiCatalog())
    }
}
