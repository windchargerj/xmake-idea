package io.xmake.lang.xmake.analysis.description.project

import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import org.junit.Assert.assertEquals
import org.junit.Test

class RenameImpactCacheTest {
    private val lib = DeclarationKey("target", emptyList(), "lib")

    @Test
    fun reusesPreviewsByDeclarationAndNewName() {
        val app = DeclarationKey("target", emptyList(), "app")
        val computations = mutableListOf<Pair<DeclarationKey, String>>()
        val cache = RenameImpactCache { key, newName ->
            computations += key to newName
            RenameImpact(listOf(key.name), listOf(newName), emptyList())
        }

        cache.impactFor(lib, "base")
        cache.impactFor(app, "base")
        cache.impactFor(app, "main")
        assertEquals(RenameImpact(listOf("lib"), listOf("base"), emptyList()), cache.impactFor(lib, "base"))
        assertEquals(listOf(lib to "base", app to "base", app to "main"), computations)
    }

    @Test
    fun revisitingTheOldestPreviewKeepsItWhenTheCacheFillsUp() {
        val computed = mutableListOf<String>()
        val cache = RenameImpactCache { _, newName ->
            computed += newName
            RenameImpact(emptyList(), emptyList(), emptyList())
        }
        repeat(RenameImpactCache.MAX_ENTRIES) { cache.impactFor(lib, "name-$it") }
        computed.clear()

        cache.impactFor(lib, "name-0")
        cache.impactFor(lib, "extra")
        cache.impactFor(lib, "name-0")
        cache.impactFor(lib, "name-1")
        assertEquals(listOf("extra", "name-1"), computed)
    }
}
