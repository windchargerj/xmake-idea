package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportBindingDestinationsTest : TestCase() {

    fun testDestinationKeepsItsModuleAndReturnCapture() {
        val destination = ImportBindingDestination(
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
        val destinations = ImportBindingDestinations(primary, shadowed, conflicts)

        assertSame(primary, destinations.primary)
        assertEquals(listOf("same-old"), destinations.shadowed.map { it.module.resolutionKey })
        assertEquals(listOf("other", "oldest"), destinations.conflicts.map { it.module.resolutionKey })
        assertEquals(ImportBindingDestinations(primary, shadowed, conflicts), destinations)
    }

    private fun destination(key: String): ImportBindingDestination =
        ImportBindingDestination(module(key))

    private fun module(key: String): ResolvedImportModuleView =
        ResolvedImportModuleView(
            modulePath = ModulePath(key),
            resolutionKey = key,
            apis = emptyList(),
            receiverBindingNames = setOf(key),
            kind = ImportedObjectKind.MODULE,
        )
}
