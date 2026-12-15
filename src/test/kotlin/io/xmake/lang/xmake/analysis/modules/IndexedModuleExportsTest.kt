package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.components.service
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

class IndexedModuleExportsTest : XMakeTestCase() {

    fun testProjectsTheIndexedApisOfAModuleInTheirOrder() {
        val lookup = project.service<ProjectApiIndex>()
        val expectedApis = lookup.importableModuleApis("core.base.json")

        val result = requireNotNull(lookup.findIndexedResolvedImportedModuleExports("core.base.json"))

        assertEquals("core.base.json", result.identifier)
        assertEquals(ImportedObjectKind.MODULE, result.kind)
        assertEquals(expectedApis, result.apis)
    }

    fun testAParentWithoutDirectApisResolvesWithoutApis() {
        val lookup = project.service<ProjectApiIndex>()
        val modulePath = listOf("core", "core.base").first { path ->
            lookup.importableModuleApis(path).isEmpty() && lookup.hasExtensionModuleOrChildren(path)
        }

        val result = requireNotNull(lookup.findIndexedResolvedImportedModuleExports(modulePath))

        assertTrue(result.apis.isEmpty())
    }

    fun testMissingModuleWithoutChildrenReturnsNull() {
        val lookup = project.service<ProjectApiIndex>()

        assertNull(lookup.findIndexedResolvedImportedModuleExports("core.base.missing"))
    }
}
