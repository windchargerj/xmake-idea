package io.xmake.lang.xmake.analysis.catalog

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.domainStateAt
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.ProjectApiSnapshot
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.project.language.XMakeApis

class ProjectApiIndexReloadTest : XMakeTestCase() {

    fun testScopeAndIndexFollowChangedPayloadEvenWhenRevisionIsReused() {
        clearApiCatalog()
        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("before_reset")))
        val api = project.xmakeAnalysis.catalog
        val file = configureXMakeLua("custom_scope('demo')\ninside()\ncustom_scope_end()")
        val offset = file.text.indexOf("inside")
        val revision = project.xmakeCatalogSource.apiCatalog().revision
        val before = api.apiDeclarationSnapshot()
        assertTrue(before.models.any { it.fullName == "before_reset" })
        assertNull(file.domainStateAt(offset).primaryScope.configurationScopeKind)

        clearApiCatalog()
        publishXMakeApis(XMakeApis(projectScopeKinds = listOf("custom_scope")))

        val generation = api.apiModificationTracker.modificationCount
        assertTrue(generation > before.modificationCount)
        assertEquals(revision, project.xmakeCatalogSource.apiCatalog().revision)
        assertEquals(generation, api.apiDeclarationSnapshot().modificationCount)
        assertTrue(api.findByName("before_reset").isEmpty())
        assertEquals(ConfigurationScopeKind.Custom("custom_scope"), file.domainStateAt(offset).primaryScope.configurationScopeKind)
    }

    fun testScopesAndDeclarationsFollowAReplacementSourceWithTheSameInitialPayload() {
        val api = project.xmakeAnalysis.catalog
        val file = configureXMakeLua("custom_scope('demo')\ninside()\ncustom_scope_end()")
        fun scopeAtCall() = file.domainStateAt(file.text.indexOf("inside")).primaryScope.configurationScopeKind

        assertNull(scopeAtCall())
        val initial = api.apiDeclarationSnapshot()
        val snapshot = project.xmakeCatalogSource.apiSnapshot()
        val replacement = FakeXMakeCatalogSource(
            allowHostFallback = snapshot.allowHostFallback,
            localProjectDirectory = snapshot.localProjectDirectory,
        )
        replacement.publishApi((snapshot.catalog as CatalogSnapshot.Ready).value)
        assertEquals(snapshot, replacement.apiSnapshot())
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, replacement, testRootDisposable)

        assertNull(scopeAtCall())
        assertTrue(api.apiModificationTracker.modificationCount > initial.modificationCount)
        assertEquals(api.apiModificationTracker.modificationCount, api.apiDeclarationSnapshot().modificationCount)

        replacement.publishApi(recordedApis {
            it.copy(projectScopeKinds = listOf("custom_scope"), descriptionBuiltinApis = listOf("replacement_global"))
        }.toTestCatalog())
        assertEquals(ConfigurationScopeKind.Custom("custom_scope"), scopeAtCall())
        assertTrue(api.findByName("replacement_global").isNotEmpty())

        publishRuntimeApiTypes()
        assertNull(scopeAtCall())
        assertTrue(api.findByName("replacement_global").isEmpty())
        assertTrue(api.findByName("set_project").isNotEmpty())
    }

    fun testLookupRefreshesAfterApiReload() {
        val lookup = project.xmakeAnalysis.catalog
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

        val lookup = project.xmakeAnalysis.catalog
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

        val lookup = project.xmakeAnalysis.catalog
        assertEquals(setOf("old_builtin"), lookup.scriptTopLevelApiNames())
        assertEquals(setOf("old_builtin", "mod"), lookup.sandboxBuiltinNames)

        publishXMakeApis(XMakeApis(
            scriptBuiltinApis = listOf("fresh_builtin"),
            scriptBuiltinModuleApis = listOf("freshmod.call")
        ))

        assertEquals(setOf("fresh_builtin"), lookup.scriptTopLevelApiNames())
        assertEquals(setOf("fresh_builtin", "freshmod"), lookup.sandboxBuiltinNames)
    }

    fun testDeclarationSnapshotsKeepTheirModelsAndModificationCountsAcrossReloads() {
        val lookup = project.xmakeAnalysis.catalog
        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("first_global")))

        val first = lookup.apiDeclarationSnapshot()
        val revision = project.xmakeCatalogSource.apiCatalog().revision
        assertTrue(lookup.isRuntimeCatalogReady)
        assertEquals(lookup.apiModificationTracker.modificationCount, first.modificationCount)
        assertTrue(first.models.any { it.fullName == "first_global" })

        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("second_global")))

        val second = lookup.apiDeclarationSnapshot()
        assertTrue(project.xmakeCatalogSource.apiCatalog().revision.value > revision.value)
        assertTrue(second.modificationCount > first.modificationCount)
        assertEquals(lookup.apiModificationTracker.modificationCount, second.modificationCount)
        assertTrue(second.models.any { it.fullName == "second_global" })
        assertTrue(second.models.none { it.fullName == "first_global" })
        assertTrue(first.models.any { it.fullName == "first_global" })
        assertTrue(first.models.none { it.fullName == "second_global" })
    }

    fun testUnavailableCatalogDoesNotBecomeReadyEmpty() {
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )

        val lookup = project.xmakeAnalysis.catalog
        val unavailable = lookup.apiDeclarationSnapshot()
        assertFalse(lookup.isRuntimeCatalogReady)
        assertNotNull(unavailable.models.singleOrNull { it.fullName == "target" })
        assertTrue(unavailable.models.none { it.fullName == "set_project" })

        publishXMakeApis(XMakeApis())
        assertTrue(lookup.apiModificationTracker.modificationCount > unavailable.modificationCount)
        assertFalse(lookup.isRuntimeCatalogReady)
    }

    fun testEnvironmentChangesInvalidateAnUnavailableApiWithoutChangingItsRevision() {
        val source = FakeXMakeCatalogSource(allowHostFallback = false)
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)
        val tracker = project.xmakeAnalysis.catalog.apiModificationTracker
        val unavailable = source.apiSnapshot()
        val initial = tracker.modificationCount

        source.localProjectDirectory = "/first"
        val configured = tracker.modificationCount
        assertTrue(configured > initial)
        source.allowHostFallback = true
        val local = tracker.modificationCount
        assertTrue(local > configured)
        source.localProjectDirectory = "/other"
        val moved = tracker.modificationCount
        assertTrue(moved > local)
        source.localProjectDirectory = "/other"
        assertEquals(moved, tracker.modificationCount)
        assertEquals(unavailable.catalog, source.apiCatalog())
        assertNull(unavailable.localProjectDirectory)
        assertFalse(unavailable.allowHostFallback)
    }

    fun testEquivalentUnavailableSnapshotsKeepFallbackDeclarationsWithoutExcessivePolling() {
        var reads = 0
        val source = object : XMakeCatalogSource {
            override fun apiSnapshot(): ProjectApiSnapshot {
                check(++reads <= 4) { "An index lookup kept polling an unavailable catalog" }
                return ProjectApiSnapshot(CatalogSnapshot.Unavailable(), allowHostFallback = false, localProjectDirectory = null)
            }

            override fun policyCatalog() = CatalogSnapshot.Unavailable()

            override fun addCatalogListener(listener: XMakeCatalogListener) = Unit

            override fun removeCatalogListener(listener: XMakeCatalogListener) = Unit
        }
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)
        val lookup = project.xmakeAnalysis.catalog

        val before = reads
        val first = lookup.apiDeclarationSnapshot()
        val second = lookup.apiDeclarationSnapshot()
        assertEquals("Each query should read one complete publication", 2, reads - before)
        assertEquals(first.modificationCount, second.modificationCount)
        assertTrue(first.models.any { it.fullName == "target" })
        assertEquals(first.models, second.models)
    }

    fun testModificationCountChangesOnlyForAChangedPayloadOrSource() {
        val lookup = project.xmakeAnalysis.catalog
        val payload = XMakeApis(descriptionBuiltinApis = listOf("stable_global"))
        publishXMakeApis(payload)
        val first = lookup.apiModificationTracker.modificationCount
        assertTrue(lookup.findByName("stable_global").isNotEmpty())

        publishXMakeApis(payload.copy())
        assertEquals(first, lookup.apiModificationTracker.modificationCount)
        assertTrue(lookup.findByName("stable_global").isNotEmpty())

        publishXMakeApis(XMakeApis(descriptionBuiltinApis = listOf("changed_global")))
        val changed = lookup.apiModificationTracker.modificationCount
        assertTrue(changed > first)
        assertTrue(lookup.findByName("stable_global").isEmpty())
        assertTrue(lookup.findByName("changed_global").isNotEmpty())

        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )
        assertTrue(lookup.apiModificationTracker.modificationCount > changed)
    }
}
