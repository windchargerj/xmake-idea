package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportBindingDestinationsTest : TestCase() {

    fun testDestinationKeepsItsModuleAndReturnCapture() {
        val destination = ImportBindingSite(
            module = module("json"),
            isReturnCapture = true,
        )

        assertEquals("json", destination.module.resolutionKey)
        assertTrue(destination.isReturnCapture)
    }

    fun testDestinationsPreservePrimaryAndOrderedOlderCandidates() {
        val primary = destination("latest")
        val shadowed = listOf(destination("same-old"))
        val conflicts = listOf(destination("other"), destination("oldest"))
        val destinations = ImportNameResolution(primary, shadowed, conflicts)

        assertSame(primary, destinations.primary)
        assertEquals(listOf("same-old"), destinations.shadowed.map { it.module.resolutionKey })
        assertEquals(listOf("other", "oldest"), destinations.conflicts.map { it.module.resolutionKey })
        assertEquals(ImportNameResolution(primary, shadowed, conflicts), destinations)
    }

    private fun destination(key: String): ImportBindingSite =
        ImportBindingSite(module(key))

    private fun module(key: String): ModuleInScope =
        ModuleInScope(
            modulePath = ModulePath(key),
            resolutionKey = key,
            apis = emptyList(),
            namesInScope = setOf(key),
            kind = ImportedObjectKind.MODULE,
        )
}
