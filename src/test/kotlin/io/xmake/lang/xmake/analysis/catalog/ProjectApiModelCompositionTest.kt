package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.CatalogRevision
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import junit.framework.TestCase

class ProjectApiModelCompositionTest : TestCase() {

    fun testUnavailableRemainsDistinctAndKeepsOnlyIndependentPositiveFacts() {
        val state = ProjectApiModelComposition.compose(CatalogSnapshot.Unavailable())

        assertTrue(state.runtimeCatalog is CatalogSnapshot.Unavailable)
        assertEquals(CatalogRevision.INITIAL.value, state.revision)
        assertNotNull(state.models.singleOrNull { it.fullName == "target" })
        assertNotNull(state.models.singleOrNull { it.fullName == "task.on_run" })
        assertNull(state.models.singleOrNull { it.fullName == "set_policy" })
        assertTrue(state.models.all { it.type is ApiType.DescriptionApi })
    }

    fun testReadyEmptyIsDistinguishableFromUnavailable() {
        val state = ProjectApiModelComposition.compose(ready(XMakeRuntimeApiFacts()))

        assertTrue(state.runtimeCatalog is CatalogSnapshot.Ready)
        assertEquals(1L, state.revision)
        assertNull(state.models.singleOrNull { it.fullName == "set_policy" })
        assertTrue(state.models.all { it.type is ApiType.DescriptionApi })
    }

    fun testReadyRuntimeModelsAndCompensationAreComposedFromOneSnapshot() {
        val state = ProjectApiModelComposition.compose(
            ready(
                XMakeRuntimeApiFacts(
                    descriptionBuiltinApis = listOf(XMakeApiName("set_project")),
                    descriptionScopeApis = listOf(XMakeApiName("target.set_policy")),
                    scriptBuiltinApis = listOf(XMakeApiName("raise")),
                ),
            ),
        )

        assertEquals(1L, state.revision)
        assertTrue(state.models.single { it.fullName == "set_project" }.type is ApiType.DescriptionApi.GlobalInterface)
        val scopedPolicy = state.models.single { it.fullName == "target.set_policy" }
        assertTrue(scopedPolicy.type is ApiType.DescriptionApi.ConfigurationItem)
        assertNull(state.models.singleOrNull { it.fullName == "set_policy" })
        assertTrue(state.models.single { it.fullName == "raise" }.type is ApiType.ScriptApi.TopLevelApi)
    }

    /** `add_subdirs` and `add_subfiles` call `includes` and add a deprecation warning
     *  (`core/base/interpreter.lua`, lines 1972-1984). The official lister never reads the
     *  interpreter's `_ROOTAPIS` registry, so neither name reaches the exported family; both are
     *  composed from source so a project that still writes one resolves it. */
    fun testTheDeprecatedIncludeAliasesAreComposedFromSource() {
        val state = ProjectApiModelComposition.compose(ready(XMakeRuntimeApiFacts()))
        val aliases = state.models.filter { it.isDeprecatedRootApi }

        assertEquals(listOf("add_subdirs", "add_subfiles"), aliases.map { it.fullName })
        assertTrue(aliases.all { it.availability.isDescriptionAvailable })
        assertTrue(aliases.all { it.type is ApiType.DescriptionApi.DeprecatedRootInterface })
    }

    /** A dump that read the interpreter's root registry is authoritative: an alias the
     *  registry no longer names is one a newer xmake removed, and no model may keep it
     *  callable. Whatever the xmake version or install layout, the binary decides. */
    fun testTheRootRegistryOfTheXmakeInUseDecidesTheDeprecatedAliases() {
        val state = ProjectApiModelComposition.compose(
            ready(XMakeRuntimeApiFacts(rootApiRegistrations = listOf("includes", "add_subfiles"))),
        )

        assertEquals(listOf("add_subfiles"), state.models.filter { it.isDeprecatedRootApi }.map { it.fullName })
    }

    /** A dump that could not read the registry keeps the source-verified list, so an older
     *  xmake (or a dump whose source failed) loses nothing it had. */
    fun testADumpWithoutARootRegistryKeepsTheSourceVerifiedAliases() {
        val state = ProjectApiModelComposition.compose(
            ready(XMakeRuntimeApiFacts(rootApiRegistrations = emptyList())),
        )

        assertEquals(listOf("add_subdirs", "add_subfiles"), state.models.filter { it.isDeprecatedRootApi }.map { it.fullName })
    }

    /** A dump whose runtime source succeeded is authoritative for the task items too: a task
     *  API it does not name is one a newer xmake removed. */
    fun testASucceededRuntimeSourceStopsSynthesizingAbsentTaskItems() {
        val state = ProjectApiModelComposition.compose(
            ready(
                XMakeRuntimeApiFacts(
                    sourcesOk = mapOf("runtime_api_registrations" to true),
                ),
            ),
        )

        assertNull(state.models.singleOrNull { it.fullName == "task.on_run" })
    }

    fun testADumpWithoutSourceStatusKeepsTheTaskFallback() {
        val state = ProjectApiModelComposition.compose(ready(XMakeRuntimeApiFacts()))

        assertNotNull(state.models.singleOrNull { it.fullName == "task.on_run" })
    }

    private fun ready(
        facts: XMakeRuntimeApiFacts,
    ): CatalogSnapshot.Ready<XMakeApiCatalog> =
        CatalogSnapshot.Ready(
            value = XMakeApiCatalog.from(facts),
            revision = CatalogRevision(1),
        )
}
