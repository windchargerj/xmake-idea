package io.xmake.lang.xmake.analysis.catalog

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.xmakeScopes
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.project.language.XMakeApis

class ProjectApiIndexReloadTest : XMakeTestCase() {

    fun testScopeAndIndexFollowChangedPayloadEvenWhenRevisionIsReused() {
        clearApiCatalog()
        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("before_reset")))
        val api = project.testProjectApiIndex()
        val file = configureXMakeLua("custom_scope('demo')\ncustom_scope_end()")
        val before = api.catalogState()
        val scopes = file.xmakeScopes()
        assertTrue(scopes.regions.none { it.configurationScopeKind is ConfigurationScopeKind.Custom })

        clearApiCatalog()
        publishXMakeApis(XMakeApis(projectScopeKinds = listOf("custom_scope")))

        val generation = api.apiModificationTracker.modificationCount
        assertTrue(generation > before.modificationCount)
        assertEquals(before.revision, api.catalogState().revision)
        assertEquals(generation, api.apiDeclarationSnapshot().modificationCount)
        assertTrue(api.findByName("before_reset").isEmpty())
        assertTrue(file.xmakeScopes().regions.any { it.configurationScopeKind == ConfigurationScopeKind.Custom("custom_scope") })
    }

    fun testSamePayloadFromReplacementSourceInvalidatesScopesAndDeclarationSnapshot() {
        val api = project.testProjectApiIndex()
        val file = configureXMakeLua("target('demo')")
        val before = file.xmakeScopes()
        val initial = api.apiDeclarationSnapshot()
        val replacement = FakeXMakeCatalogSource()
        replacement.publishApi(recordedApis().toTestCatalog())
        assertEquals(project.xmakeCatalogSource.apiCatalog(), replacement.apiCatalog())
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, replacement, testRootDisposable)

        assertNotSame(before, file.xmakeScopes())
        assertTrue(api.apiModificationTracker.modificationCount > initial.modificationCount)
        assertEquals(api.apiModificationTracker.modificationCount, api.apiDeclarationSnapshot().modificationCount)
    }

    fun testLookupRefreshesAfterApiReload() {
        val lookup = project.testProjectApiIndex()
        assertTrue(lookup.findByName("set_project").isNotEmpty())

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        assertTrue(lookup.findByName("fresh_global").isNotEmpty())
        assertTrue(lookup.findByName("set_project").isEmpty())
    }

    fun testLookupRefreshesAfterSameApisInstanceIsMutatedAndReloaded() {
        val mutableDescriptionApis = mutableListOf("mutable_old_global")
        val apis = XMakeApis(descriptionBuiltinApis = mutableDescriptionApis)
        publishXMakeApis(apis)

        val lookup = project.testProjectApiIndex()
        assertTrue(lookup.findByName("mutable_old_global").isNotEmpty())

        mutableDescriptionApis.clear()
        mutableDescriptionApis.add("mutable_fresh_global")
        publishXMakeApis(apis)

        assertTrue(lookup.findByName("mutable_fresh_global").isNotEmpty())
        assertTrue(lookup.findByName("mutable_old_global").isEmpty())
    }

    fun testScriptTopLevelApiNamesRefreshAfterApiReload() {
        publishXMakeApis(XMakeApis(
            scriptBuiltinApis = listOf("old_builtin"),
            scriptBuiltinModuleApis = listOf("mod.call"),
            scriptExtensionModuleApis = listOf("ext.call"),
            scriptInstanceApis = listOf("string:trim")
        ))

        val lookup = project.testProjectApiIndex()
        assertEquals(setOf("old_builtin"), lookup.scriptTopLevelApiNames())

        publishXMakeApis(XMakeApis(
            scriptBuiltinApis = listOf("fresh_builtin"),
            scriptBuiltinModuleApis = listOf("freshmod.call")
        ))

        assertEquals(setOf("fresh_builtin"), lookup.scriptTopLevelApiNames())
    }

    fun testCatalogStateKeepsRevisionAndModelsFromTheSameSnapshot() {
        val lookup = project.testProjectApiIndex()
        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("first_global")))

        val first = lookup.catalogState()
        assertTrue(first.runtimeCatalog is CatalogSnapshot.Ready)
        assertTrue(first.models.any { it.fullName == "first_global" })

        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("second_global")))

        val second = lookup.catalogState()
        assertTrue(second.revision > first.revision)
        assertTrue(second.models.any { it.fullName == "second_global" })
        assertTrue(second.models.none { it.fullName == "first_global" })
        assertEquals(second.runtimeCatalog.revision.value, second.revision)
    }

    fun testUnavailableCatalogDoesNotBecomeReadyEmpty() {
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )

        val state = project.testProjectApiIndex().catalogState()

        assertTrue(state.runtimeCatalog is CatalogSnapshot.Unavailable)
        assertNotNull(state.models.singleOrNull { it.fullName == "target" })
        assertNull(state.models.singleOrNull { it.fullName == "set_project" })
    }

    fun testEquivalentUnavailableSnapshotsReuseTheIndex() {
        var reads = 0
        val source = object : XMakeCatalogSource {
            override fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog> {
                check(++reads <= 4) { "An index lookup kept polling an unavailable catalog" }
                return CatalogSnapshot.Unavailable()
            }

            override fun policyCatalog() = CatalogSnapshot.Unavailable()

            override fun addCatalogListener(listener: XMakeCatalogListener) = Unit

            override fun removeCatalogListener(listener: XMakeCatalogListener) = Unit
        }
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)
        val lookup = project.testProjectApiIndex()

        val first = lookup.catalogState()
        assertTrue(first.runtimeCatalog is CatalogSnapshot.Unavailable)
        assertSame(first, lookup.catalogState())
    }

    fun testModificationCountChangesOnlyForAChangedPayloadOrSource() {
        val lookup = project.testProjectApiIndex()
        val payload = XMakeApis(descriptionBuiltinApis = listOf("stable_global"))
        publishXMakeApis(payload)
        val firstState = lookup.catalogState()
        val first = firstState.modificationCount

        publishXMakeApis(payload.copy())
        assertEquals(first, lookup.apiModificationTracker.modificationCount)
        assertSame(firstState.index, lookup.catalogState().index)

        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("changed_global")))
        val changed = lookup.apiModificationTracker.modificationCount
        assertTrue(changed > first)

        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )
        assertTrue(lookup.apiModificationTracker.modificationCount > changed)
    }
}
