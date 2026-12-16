package io.xmake.project.language

import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionTargetManager
import com.intellij.execution.RunManager
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.wsl.WSLDistribution
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMAKE_APIS_FIXTURE_V3_1_2_NAME
import io.xmake.lang.xmake.catalog.CatalogRevision
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeEngineListener
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.project.XMakeCatalogRefreshTrigger
import io.xmake.project.XMakeInfoActivity
import io.xmake.project.XMakeInfoChange
import io.xmake.project.XMakeInfoManager
import io.xmake.project.XMakeSettings
import io.xmake.project.context.XMakeCommandEnvironment
import io.xmake.project.context.XMakeRuntimeContext
import io.xmake.project.context.runtimeContext
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.XMakeProjectDirectoryResolutionService
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.XMakeVersionRefusal
import io.xmake.project.toolkit.XMakeVersionRefusalException
import io.xmake.project.xmakeSettings
import io.xmake.run.XMakeRunConfigurationType
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.XMakeCommandException
import io.xmake.run.target.XMakeBuildProfileExecutionTarget
import io.xmake.run.target.XMakeProfileSelection
import io.xmake.run.target.xmakeProfileSelection
import io.xmake.utils.execute.ProcessTimeoutException
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

class XMakeRuntimeCatalogServiceTest : BasePlatformTestCase() {

    private lateinit var source: XMakeRuntimeCatalogService
    private lateinit var previousTrigger: XMakeCatalogRefreshTrigger
    private var previousAutoPopup = false

    override fun setUp() {
        super.setUp()
        previousTrigger = project.xmakeSettings.catalogRefreshTrigger
        previousAutoPopup = CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO
        CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO = false
        source = XMakeRuntimeCatalogService(project)
        Disposer.register(testRootDisposable, source)
    }

    override fun tearDown() {
        try {
            CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO = previousAutoPopup
            XMakeSettings.getInstance(project).catalogRefreshTrigger(previousTrigger)
            // The framework keeps the project, and with it its profile manager, between the
            // tests of a class: a profile this class wrote would answer the next test.
            project.xmakeBuildProfiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
        } finally {
            super.tearDown()
        }
    }

    fun testProjectServiceBindingResolvesTheApprovedInterface() {
        val source = project.service<XMakeCatalogSource>()

        assertTrue(source is XMakeRuntimeCatalogService)
        assertSame(source, project.service<XMakeCatalogSource>())
    }

    /** Project-wide notifications belong to the installed service. Leave the descriptor's
     *  binding intact for tests of the platform service itself. */
    private fun installProjectCatalog(engineListener: XMakeEngineListener? = null) {
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)
        if (engineListener != null) {
            project.registerOrReplaceServiceInstance(XMakeEngineListener::class.java, engineListener, testRootDisposable)
        }
    }

    fun testAnUntrustedProjectDoesNotQueueADumpUntilTrusted() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            assertFalse(TrustedProjects.isProjectTrusted(project))
            val requests = source.refreshesAskedForCount

            installProjectCatalog()
            runBlocking { XMakeInfoActivity().execute(project) }
            assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
            source.requestRefresh()
            assertEquals(requests, source.refreshesAskedForCount)

            TrustedProjects.setProjectTrusted(project, true)
            assertEquals(requests + 1, source.refreshesAskedForCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }

    /** The project that is not trusted gets no dump at all: none is queued, so none runs and
     *  no attempt is recorded. Trusted, the refresh runs and stops where this project has no
     *  xmake selected, which is that failure and no dump either. */
    fun testAnUntrustedProjectRunsNoDumpAndTrustStartsTheRefresh() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
            source.requestRefresh()
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

            assertEquals(0, source.refreshesAskedForCount)
            assertEquals(0, source.dumpsRunCount)
            assertEquals("Not refreshed yet.", source.lastRefreshResult())

            TrustedProjects.setProjectTrusted(project, true)
            val deadline = System.currentTimeMillis() + 10_000
            while (source.refreshPending && System.currentTimeMillis() < deadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }

            assertTrue(source.editorsShowNoXmake())
            assertEquals(
                "Last refresh failed (no build profile selects an xmake); no API catalog until a refresh succeeds.",
                source.lastRefreshResult(),
            )
            assertEquals(0, source.dumpsRunCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }

    fun testInitialSnapshotsAreUnavailableAndIndependent() {
        assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
        assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
        assertEquals(CatalogRevision.INITIAL, source.apiCatalog().revision)
        assertEquals(CatalogRevision.INITIAL, source.policyCatalog().revision)
    }

    fun testCompleteEmptyApiSuccessIsReadyAndFailureRetainsIt() {
        val successGeneration = source.nextApiGeneration()
        assertTrue(
            source.recordApiSuccess(successGeneration, XMakeApis()),
        )
        val ready = source.apiCatalog()

        assertTrue(ready is CatalogSnapshot.Ready)
        assertEquals(CatalogRevision(1), ready.revision)
        assertTrue((ready as CatalogSnapshot.Ready).value.descriptionBuiltinApis.isEmpty())

        val equivalentGeneration = source.nextApiGeneration()
        assertFalse(source.recordApiSuccess(equivalentGeneration, XMakeApis()))
        assertSame(ready, source.apiCatalog())

        val failureGeneration = source.nextApiGeneration()
        assertFalse(source.recordApiFailure(failureGeneration, XMakeCatalogRefreshFailureKind.JSON_PARSE))
        assertSame(ready, source.apiCatalog())
    }

    fun testFailureAfterSuccessKeepsLastKnownGoodAvailable() {
        val successGeneration = source.nextApiGeneration()
        source.recordApiSuccess(
            successGeneration,
            XMakeApis(descriptionBuiltinApis = listOf("known")),
        )
        val ready = source.apiCatalog()

        val failureGeneration = source.nextApiGeneration()
        source.recordApiFailure(failureGeneration, XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)

        assertSame(ready, source.apiCatalog())
        assertEquals(
            listOf(XMakeApiName("known")),
            (source.apiCatalog() as CatalogSnapshot.Ready).value.descriptionBuiltinApis,
        )
    }

    fun testPublishedCatalogAndRefreshSummaryKeepTheirValuesWhenTheDumpChanges() {
        val statuses = mutableMapOf("scope" to true)
        val parameters = mutableListOf("name", "options")
        val files = mutableListOf("/project/xmake.lua")
        val modules = mutableListOf("/second", "/first")
        val scopes = mutableListOf("custom")
        val values = mutableListOf("debug")
        val windows = mutableListOf("windows")
        val errors = mutableListOf("policies: unavailable")
        val dump = XMakeApis(
            sourcesOk = statuses,
            signatures = mapOf("target" to XMakeApiParamSignature(nparams = 2, params = parameters)),
            descriptionFiles = files,
            installLayout = XMakeInstallLayout(moduleDirectories = modules),
            projectScopeKinds = scopes,
            apiValueChecks = listOf(XMakeApiValueCheck("target", "mode", values, windows)),
            errors = errors,
            xmakeVersion = "3.1",
        )
        source.recordApiSuccess(source.nextApiGeneration(), dump)
        val published = source.apiSnapshot()
        statuses["scope"] = false
        parameters.clear()
        files.clear()
        modules.reverse()
        scopes.clear()
        values.clear()
        windows.clear()
        errors.clear()

        val catalog = (published.catalog as CatalogSnapshot.Ready).value
        assertEquals(mapOf("scope" to true), catalog.sourcesOk)
        assertEquals(listOf("name", "options"), catalog.parameterSignatures.getValue("target").names)
        val environment = requireNotNull(published.environment)
        assertEquals(listOf("/project/xmake.lua"), environment.descriptionFiles)
        assertEquals(listOf("/second", "/first"), environment.installation?.moduleDirectories)
        assertEquals(listOf("custom"), environment.projectScopeKinds)
        val check = catalog.valueEnumerations.checks.single()
        assertEquals(listOf(XMakeApiName("debug")), check.values)
        assertEquals(listOf(XMakeApiName("windows")), check.windowsClValues)
        assertEquals(
            "Last refresh: OK, 3.1; the xmake in use answered incompletely: policies: unavailable.",
            source.lastRefreshResult(),
        )

        source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.JSON_PARSE)
        assertEquals(published, source.apiSnapshot())
        assertEquals(
            "Last refresh failed (the answer of xmake could not be read); the previous answer is still in use.",
            source.lastRefreshResult(),
        )
        source.recordApiSuccess(source.nextApiGeneration(), dump)
        assertTrue(source.apiCatalog().revision.value > published.catalog.revision.value)
        assertEquals("Last refresh: OK, 3.1.", source.lastRefreshResult())
        assertEquals(listOf("/second", "/first"), environment.installation?.moduleDirectories)
        assertEquals(listOf("/first", "/second"), source.apiSnapshot().environment?.installation?.moduleDirectories)
    }

    fun testDiagnosticChangesUpdateSettingsWithoutInvalidatingTheApi() {
        val dump = XMakeApis(xmakeVersion = "3.1", errors = listOf("policies: unavailable"))
        source.recordApiSuccess(source.nextApiGeneration(), dump)
        val before = source.apiSnapshot()
        assertTrue(source.lastRefreshResult().contains("policies: unavailable"))

        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), dump.copy(errors = emptyList())))
        assertEquals(before, source.apiSnapshot())
        assertEquals("Last refresh: OK, 3.1.", source.lastRefreshResult())
    }

    fun testStaleApiGenerationCannotOverwriteLatestSuccess() {
        val older = source.nextApiGeneration()
        val newer = source.nextApiGeneration()

        assertTrue(
            source.recordApiSuccess(
                newer,
                XMakeApis(descriptionBuiltinApis = listOf("new")),
            ),
        )
        assertFalse(
            source.recordApiSuccess(
                older,
                XMakeApis(descriptionBuiltinApis = listOf("old")),
            ),
        )

        assertFalse(source.recordApiFailure(newer, XMakeCatalogRefreshFailureKind.JSON_PARSE))
        assertEquals("Last refresh: OK.", source.lastRefreshResult())
        val catalog = (source.apiCatalog() as CatalogSnapshot.Ready).value
        assertEquals(listOf(XMakeApiName("new")), catalog.descriptionBuiltinApis)
    }

    /** A refresh that fails after its dump answered does not turn the answer into a failure:
     *  the attempt keeps the outcome recorded for it first. */
    fun testAnAttemptKeepsTheOutcomeFirstRecordedForIt() {
        val generation = source.nextApiGeneration()
        source.recordApiSuccess(generation, XMakeApis(descriptionBuiltinApis = listOf("known")))

        assertFalse(source.recordApiFailure(generation, XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT))
        assertEquals("Last refresh: OK.", source.lastRefreshResult())
    }

    /** A query that threw fails of what the executor reports: the project refusing the xmake
     *  version, a command that could not start because its toolkit is unavailable or its
     *  process failed, or one that exited with an error. */
    fun testAThrownQueryFailsOfWhatTheExecutorReports() {
        val toolkit = Toolkit(name = "xmake", host = ToolkitHost(ToolkitHostType.LOCAL, null), path = "/usr/bin/xmake")
        val refusal = XMakeVersionRefusalException(
            XMakeVersionRefusal(toolkit, "3.0.0"),
            XMakeCommandException(1, "xmake lua dump.lua", "xmake v2.8.7 < v3.0.0, please run"),
        )

        assertEquals(XMakeCatalogRefreshFailureKind.VERSION_REFUSAL, failureKindOf(refusal))
        assertEquals(
            XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT,
            failureKindOf(XMakeCommandException(2, "xmake lua dump.lua", "")),
        )
        assertEquals(
            XMakeCatalogRefreshFailureKind.PROCESS_CREATION,
            failureKindOf(RuntimeConfigurationError("XMake toolkit is not set, is unavailable in this project")),
        )
        assertEquals(
            XMakeCatalogRefreshFailureKind.PROCESS_CREATION,
            failureKindOf(ExecutionException("Failed to start XMake command")),
        )
        assertEquals(
            XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT,
            failureKindOf(ProcessTimeoutException("XMake command did not finish")),
        )
    }

    /** The dump answers the policies with the apis, and one answer serves both catalogs. An
     *  xmake that names no policies leaves the editors no policy catalog, not the one of the
     *  installation that answered before it. */
    fun testOneAnswerCarriesTheApisAndThePolicies() {
        val withPolicies = XMakeApis(
            policies = listOf(
                XMakePolicy("build.warning"),
                XMakePolicy("check.auto_ignore_flags", defaultValue = JsonPrimitive(true)),
            ),
        )
        source.recordApiSuccess(source.nextApiGeneration(), withPolicies)

        assertTrue(source.apiCatalog() is CatalogSnapshot.Ready)
        val policies = source.policyCatalog()
        assertTrue(policies is CatalogSnapshot.Ready)
        assertEquals(
            listOf("build.warning", "check.auto_ignore_flags"),
            (policies as CatalogSnapshot.Ready).value.definitions.map { it.name.value },
        )

        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), withPolicies))
        assertSame(policies, source.policyCatalog())

        // The same APIs with no policies are still another answer.
        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis()))
        assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
    }

    fun testPolicyAvailabilityChangesWithoutInvalidatingApiNames() {
        val answer = XMakeApis(descriptionBuiltinApis = listOf("set_project"))
        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), answer))
        val apis = source.apiCatalog()
        val missing = source.policyCatalog()
        assertTrue(missing is CatalogSnapshot.Unavailable)

        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), answer.copy(policies = emptyList())))
        val empty = source.policyCatalog() as CatalogSnapshot.Ready
        assertTrue(empty.value.definitions.isEmpty())
        assertEquals(missing.revision.next(), empty.revision)
        assertSame(apis, source.apiCatalog())

        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), answer))
        val unavailable = source.policyCatalog()
        assertTrue(unavailable is CatalogSnapshot.Unavailable)
        assertEquals(empty.revision.next(), unavailable.revision)
        assertSame(apis, source.apiCatalog())
        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), answer))
        assertSame(unavailable, source.policyCatalog())
    }

    fun testPolicyMappingPreservesBooleanStringAndUnknownTokens() {
        source.recordApiSuccess(
            source.nextApiGeneration(),
            XMakeApis(
                policies = listOf(
                    XMakePolicy("boolean", defaultValue = JsonPrimitive(false)),
                    XMakePolicy("string", defaultValue = JsonPrimitive("false")),
                    XMakePolicy("unknown", defaultValue = null),
                ),
            ),
        )

        val definitions = (source.policyCatalog() as CatalogSnapshot.Ready).value.definitions
            .associateBy { it.name.value }
        val boolean = definitions.getValue("boolean").valueSchema as XMakePolicyValueSchema.Partial
        val string = definitions.getValue("string").valueSchema as XMakePolicyValueSchema.Partial

        assertEquals("false", boolean.exportedDefault.value)
        assertEquals("\"false\"", string.exportedDefault.value)
        assertEquals(XMakePolicyValueSchema.Unknown, definitions.getValue("unknown").valueSchema)
    }

    fun testAFailedRefreshKeepsThePoliciesItAlreadyHas() {
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(policies = listOf(XMakePolicy("known.policy"))))
        val ready = source.policyCatalog()

        source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)

        assertSame(ready, source.policyCatalog())
    }

    fun testStartupRequestsARefreshWithoutReadingTheCatalog() {
        installProjectCatalog()
        runBlocking { XMakeInfoActivity().execute(project) }
        assertEquals(1, source.refreshesAskedForCount)
    }

    fun testNeitherInitialNorRepeatedReadsScheduleRefreshes() {
        repeat(5) {
            source.apiCatalog()
            source.policyCatalog()
            val snapshot = source.apiSnapshot()
            assertFalse(snapshot.allowHostFallback)
            assertNull(snapshot.localProjectDirectory)
        }
        assertEquals(0, source.refreshesAskedForCount)
    }

    fun testAsksAgainOnEveryChange() {
        // The test framework keeps the project, and with it its services, between the tests of a class.
        io.xmake.project.XMakeSettings.getInstance(project).catalogRefreshTrigger(XMakeCatalogRefreshTrigger.EVERY_CHANGE)

        XMakeInfoChange.entries.forEach { change ->
            project.messageBus.syncPublisher(XMakeInfoManager.TOPIC).cachesChanged(change)
        }
        project.messageBus.syncPublisher(XMakeBuildProfileManager.TOPIC).profilesChanged()

        assertEquals(XMakeInfoChange.entries.size + 1, source.refreshesAskedForCount)
    }

    fun testEachProjectEventSchedulesOneRefreshIncludingDirectoryRecovery() {
        val before = source.refreshesAskedForCount
        project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()
        assertEquals(before + 1, source.refreshesAskedForCount)
        project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()
        assertEquals(before + 2, source.refreshesAskedForCount)
        project.messageBus.syncPublisher(XMakeProjectDirectoryResolutionService.TOPIC).projectDirectoryResolutionUpdated()
        assertEquals(before + 3, source.refreshesAskedForCount)
    }

    fun testAsksAgainWithoutFollowingAnXmakeLuaChangeWhenToldSo() {
        io.xmake.project.XMakeSettings.getInstance(project).catalogRefreshTrigger(XMakeCatalogRefreshTrigger.EXCEPT_SCRIPT_CHANGES)

        project.messageBus.syncPublisher(XMakeInfoManager.TOPIC).cachesChanged(XMakeInfoChange.PROJECT_SCRIPT)

        assertEquals(0, source.refreshesAskedForCount)

        XMakeInfoChange.entries.filter { it != XMakeInfoChange.PROJECT_SCRIPT }.forEach { change ->
            project.messageBus.syncPublisher(XMakeInfoManager.TOPIC).cachesChanged(change)
        }
        project.messageBus.syncPublisher(XMakeBuildProfileManager.TOPIC).profilesChanged()
        source.requestRefresh()

        assertEquals(XMakeInfoChange.entries.size + 1, source.refreshesAskedForCount)
    }

    fun testBoundSourceCanBeReplacedByTestOnlyFake() {
        val fake = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            fake,
            testRootDisposable,
        )

        assertSame(fake, project.service<XMakeCatalogSource>())
    }

    /** A catalog answers for the installation that was asked. Until the installation in use
     *  answers, the previous installation's catalog is no answer for it: completion and the
     *  diagnostics stay silent rather than judging a 2.8.7 project against a 3.1.2 catalog. */
    fun testACatalogAnswersOnlyForTheInstallationThatWasAsked() {
        val profile = XMakeBuildProfile(id = "profile", toolkitId = "installed-a")
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(descriptionBuiltinApis = listOf("add_embeddirs")))
        assertTrue(source.apiCatalog() is CatalogSnapshot.Ready)

        // The profile now names another installation; its answer has not arrived.
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile.copy(toolkitId = "installed-b")))
        val waiting = source.apiCatalog()
        assertTrue(waiting is CatalogSnapshot.Unavailable)
        assertSame(waiting, source.apiCatalog())

        // The new installation answers, and the catalog serves again.
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(descriptionBuiltinApis = listOf("add_embeddirs")))
        assertTrue(source.apiCatalog() is CatalogSnapshot.Ready)
    }

    fun testActiveTargetSwitchRejectsLateAnswersEvenWithTheSameToolkit() {
        val first = XMakeBuildProfile(id = "one", name = "One", toolkitId = "shared")
        val second = first.copy(id = "two", name = "Two", buildMode = "debug")
        val edited = second.copy(buildDirectory = "out")
        project.xmakeBuildProfiles.replaceProfiles(listOf(first, second))
        val runs = RunManager.getInstance(project)
        val original = runs.selectedConfiguration
        val targets = ExecutionTargetManager.getInstance(project)
        val originalTarget = ExecutionTargetManager.getActiveTarget(project)
        val settings = runs.createConfiguration("catalog", XMakeRunConfigurationType.getInstance().factory)
        runs.addConfiguration(settings)
        try {
            runs.selectedConfiguration = settings
            targets.setActiveTarget(XMakeBuildProfileExecutionTarget(project, first))
            assertEquals(first, project.xmakeProfileSelection.profile)
            source.requestRefresh()
            awaitRefreshSettled()
            val answer = XMakeApis(descriptionBuiltinApis = listOf("first"), policies = listOf(XMakePolicy("first")))
            source.recordApiSuccess(source.nextApiGeneration(), answer)
            val firstCatalog = source.apiCatalog()
            project.xmakeBuildProfiles.replaceProfiles(listOf(first, edited))
            assertSame("editing an inactive profile keeps the active catalog", firstCatalog, source.apiCatalog())
            source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)
            assertSame(firstCatalog, source.apiCatalog())
            val late = source.nextApiGeneration()
            val requests = source.refreshesAskedForCount

            targets.setActiveTarget(XMakeBuildProfileExecutionTarget(project, edited))
            assertEquals(edited, project.xmakeProfileSelection.profile)
            assertTrue(source.refreshesAskedForCount > requests)
            assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
            assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
            assertNull(source.apiSnapshot().environment)
            assertEquals("Not refreshed yet.", source.lastRefreshResult())
            assertFalse(source.recordApiSuccess(late, answer))
            source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)
            assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)

            source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(descriptionBuiltinApis = listOf("second")))
            val ready = source.apiCatalog()
            assertFalse(source.recordApiSuccess(late, answer))
            assertFalse(source.recordApiFailure(late, XMakeCatalogRefreshFailureKind.JSON_PARSE))
            assertSame(ready, source.apiCatalog())
            assertEquals("Last refresh: OK.", source.lastRefreshResult())
        } finally {
            runs.selectedConfiguration = original
            runs.removeConfiguration(settings)
            targets.setActiveTarget(originalTarget)
        }
    }

    fun testProfileEditsDirectoryAndToolkitChangesInvalidateBeforeDebounce() {
        val profile = XMakeBuildProfile(id = "same", toolkitId = "shared")
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))
        val directories = project.xmakeProjectDirectories
        val original = directories.state
        fun checkSwitch(change: () -> Unit) {
            val answer = XMakeApis(policies = listOf(XMakePolicy("old")))
            source.recordApiSuccess(source.nextApiGeneration(), answer)
            val generation = source.nextApiGeneration()
            val requests = source.refreshesAskedForCount
            change()
            assertTrue(source.refreshesAskedForCount > requests)
            assertFalse(source.recordApiSuccess(generation, answer))
            assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
            assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
            assertNull(source.apiSnapshot().environment)
            assertEquals("Waiting for the selected xmake to answer.", source.lastRefreshResult())
        }
        try {
            checkSwitch {
                project.xmakeBuildProfiles.replaceProfiles(listOf(profile.copy(configureArguments = "--feature=y")))
            }
            checkSwitch {
                directories.replaceState(XMakeProjectDirectoryState(localDirectory = "${project.basePath}/other"))
            }
            checkSwitch {
                project.messageBus.syncPublisher(XMakeInfoManager.TOPIC).cachesChanged(XMakeInfoChange.PROJECT_DIRECTORY)
            }
            checkSwitch { project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged() }
        } finally {
            directories.replaceState(original)
        }
    }

    fun testLocalFallbackRequiresAnUnambiguousLocalProjectWithoutAToolkit() {
        val empty = XMakeProfileSelection(null, null, hasProfiles = false)
        val local = XMakeRuntimeContext(empty, null, project.basePath ?: "local")
        assertTrue(local.allowHostFallback)
        assertFalse(local.copy(localProjectDirectory = null).allowHostFallback)
        assertFalse(local.copy(selection = empty.copy(hasProfiles = true)).allowHostFallback)
        val profile = XMakeBuildProfile(toolkitId = "missing")
        val selected = empty.copy(profile = profile, hasProfiles = true)
        assertFalse(local.copy(selection = selected).allowHostFallback)
        val ssh = Toolkit(host = ToolkitHost(ToolkitHostType.SSH, "dev@host:22"), path = "/bin/xmake")
        val remote = XMakeCommandEnvironment(ssh, "/remote/\u0000", "/config")
            .runtimeContext(selected, RemotePathMapper { null })
        assertNull(remote.localProjectDirectory)
        assertFalse(remote.allowHostFallback)
    }

    /** A burst of refresh requests answers once, and a request made after that answer
     *  answers once more. */
    fun testABurstOfRefreshRequestsAnswersOnceAndANewerRequestAnswersAgain() {
        installProjectCatalog()
        val told = ConcurrentLinkedQueue<String>()
        project.messageBus.connect(testRootDisposable).subscribe(
            XMakeCatalogRefreshed.TOPIC,
            XMakeCatalogRefreshed.Listener { told += source.lastRefreshResult() },
        )
        awaitAnnouncementsSettled()
        awaitRefreshSettled()
        awaitTold(told, 0)
        told.clear()

        source.requestRefresh()
        source.requestRefresh()
        source.requestRefresh()
        awaitRefreshSettled()
        awaitTold(told, 1)
        assertEquals("a burst of requests answers once", 1, told.size)

        source.requestRefresh()
        awaitRefreshSettled()
        awaitTold(told, 2)
        assertEquals("a newer request answers again", 2, told.size)
    }

    /** Waits until the topic told [count] refreshes, then for a while longer: the topic is told
     *  on the UI thread, after the answer that tells it has ended, and one more answer of the
     *  same burst would tell one more. */
    private fun awaitTold(told: ConcurrentLinkedQueue<String>, count: Int) {
        val deadline = System.currentTimeMillis() + 10_000
        while (told.size < count && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        val quiet = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < quiet) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
    }

    /** Waits until no information change was announced for a while, then for the refresh one
     *  may have asked for: a toolkit detection that answers late announces a change of its
     *  own, and the burst test counts the refreshes of the requests it makes itself. */
    private fun awaitAnnouncementsSettled() {
        var lastAnnounced = System.currentTimeMillis()
        project.messageBus.connect(testRootDisposable).subscribe(
            XMakeInfoManager.TOPIC,
            XMakeInfoManager.Listener { lastAnnounced = System.currentTimeMillis() },
        )
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() - lastAnnounced < 1_500 && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(50)
        }
    }

    /** Waits for the refresh xmake was asked for to answer. */
    private fun awaitRefreshSettled() {
        val deadline = System.currentTimeMillis() + 10_000
        while (source.refreshPending && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        assertFalse("the refresh never settled", source.refreshPending)
    }

    fun testTheSameEngineFromANewInstallationReplacesTheWaitingDialect() {
        var changes = 0
        installProjectCatalog { changes++ }
        val profile = XMakeBuildProfile(id = "profile", toolkitId = "installed-a")
        val answer = XMakeApis(engineCapabilities = engineOfLua54)
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))
        source.recordApiSuccess(source.nextApiGeneration(), answer)
        assertEquals(1, changes)

        project.xmakeBuildProfiles.replaceProfiles(listOf(profile.copy(toolkitId = "installed-b")))
        assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
        assertEquals("the old dialect must be withdrawn immediately", 2, changes)
        source.recordApiSuccess(source.nextApiGeneration(), answer)

        assertEquals(3, changes)
    }

    /** What the settings page tells of the refreshes so far: nothing before the first one,
     *  the xmake that answered, and once one failed, why and what the editors get instead. */
    fun testTheLastRefreshIsToldWithItsOutcome() {
        val profile = XMakeBuildProfile(id = "profile", toolkitId = "installed-a")
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))
        assertEquals("Not refreshed yet.", source.lastRefreshResult())

        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis())
        assertEquals("Last refresh: OK.", source.lastRefreshResult())

        source.recordApiSuccess(
            source.nextApiGeneration(),
            XMakeApis(xmakeVersion = "xmake v3.1.2+"),
        )
        assertEquals("Last refresh: OK, xmake v3.1.2+.", source.lastRefreshResult())

        // The profile names another installation; the answer held is not its.
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile.copy(toolkitId = "installed-b")))
        assertEquals("Waiting for the selected xmake to answer.", source.lastRefreshResult())

        source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)
        assertEquals(
            "Last refresh failed (xmake exited with an error); no API catalog until a refresh succeeds.",
            source.lastRefreshResult(),
        )

        // Returning to A cannot resurrect its old answer or inherit B's failure.
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))
        assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
        assertNull(source.apiSnapshot().environment)
        assertEquals("Not refreshed yet.", source.lastRefreshResult())
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis())
        source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)
        assertEquals(
            "Last refresh failed (xmake exited with an error); the previous answer is still in use.",
            source.lastRefreshResult(),
        )
    }

    /** xmake answers without loading the project's description when that fails to load: the
     *  scope kinds are then its own alone, which the settings page says. */
    fun testADescriptionThatDidNotLoadIsToldAsSuch() {
        val profile = XMakeBuildProfile(id = "profile", toolkitId = "installed-a")
        project.xmakeBuildProfiles.replaceProfiles(listOf(profile))

        source.recordApiSuccess(
            source.nextApiGeneration(),
            XMakeApis(xmakeVersion = "xmake v3.1.2+", projectDescriptionLoaded = false),
        )
        assertEquals(
            "Last refresh: OK, xmake v3.1.2+; the project's description did not load, so the scope kinds are xmake's own.",
            source.lastRefreshResult(),
        )

        source.recordApiSuccess(
            source.nextApiGeneration(),
            XMakeApis(xmakeVersion = "xmake v3.1.2+", projectDescriptionLoaded = true),
        )
        assertEquals("Last refresh: OK, xmake v3.1.2+.", source.lastRefreshResult())
    }

    /** A refresh that failed before any answer names the project's refusal of the xmake
     *  version, and the editors get no catalog. */
    fun testAVersionRefusalIsToldAsSuch() {
        val nothingHeld = XMakeRuntimeCatalogService(project)
        Disposer.register(testRootDisposable, nothingHeld)

        nothingHeld.recordApiFailure(
            nothingHeld.nextApiGeneration(),
            XMakeCatalogRefreshFailureKind.VERSION_REFUSAL,
        )

        assertEquals(
            "Last refresh failed (the project requires a newer xmake); no API catalog until a refresh succeeds.",
            nothingHeld.lastRefreshResult(),
        )
    }

    /** A build profile that names no xmake and an xmake process that could not start are two
     *  failures, and the settings page tells which one the last refresh was. */
    fun testAMissingXmakeIsToldApartFromAProcessThatCouldNotStart() {
        val nothingHeld = XMakeRuntimeCatalogService(project)
        Disposer.register(testRootDisposable, nothingHeld)

        nothingHeld.recordApiFailure(
            nothingHeld.nextApiGeneration(),
            XMakeCatalogRefreshFailureKind.PROCESS_CREATION,
        )

        assertEquals(
            "Last refresh failed (the xmake process could not start); no API catalog until a refresh succeeds.",
            nothingHeld.lastRefreshResult(),
        )
    }

    /** A refresh ends by telling its listeners, once its outcome is in: the settings page
     *  then shows it rather than the outcome before. The project keeps another instance of
     *  the service across the tests of this class, and its refreshes tell too; this one
     *  holds an answer of its own, so what its refresh tells can be told from theirs. The
     *  refresh failed because no build profile names an xmake, which is its own failure. */
    /** A catalog that changed is told through the port to whoever reads it: the answer may
     *  change what the editors draw while no file and no caret moved. An answer that changed
     *  nothing is told to no one. */
    fun testAnotherCatalogAnswerIsToldThroughThePort() {
        var told = 0
        source.addCatalogListener(XMakeCatalogListener { told++ })

        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(xmakeVersion = "xmake v3.1.2+")))
        assertEquals(1, told)

        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(xmakeVersion = "xmake v3.1.2+")))
        assertEquals("an answer that changed nothing tells no one", 1, told)
    }

    fun testWorkerPublicationReachesTheEditorEvenWhenOnlyTheBannerChangesNext() {
        val app = ApplicationManager.getApplication()
        val publicationsOnEdt = ConcurrentLinkedQueue<Boolean>()
        val engineChangesOnEdt = ConcurrentLinkedQueue<Boolean>()
        installProjectCatalog { engineChangesOnEdt += app.isDispatchThread }
        source.addCatalogListener { publicationsOnEdt += app.isDispatchThread }

        // Keep the EDT busy until both publications have completed on the worker.
        runBlocking(Dispatchers.IO) {
            source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(engineCapabilities = engineOfLua54))
            source.recordApiFailure(source.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED)
        }
        assertEquals(listOf(false), publicationsOnEdt.toList())
        assertTrue(source.editorsShowNoXmake())
        assertTrue(engineChangesOnEdt.isEmpty())
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(listOf(true), engineChangesOnEdt.toList())
    }

    fun testReplacingTheCatalogDropsQueuedEditorWorkAndRestoringItAllowsAnotherRefresh() {
        val engineChangesOnEdt = ConcurrentLinkedQueue<Boolean>()
        installProjectCatalog { engineChangesOnEdt += ApplicationManager.getApplication().isDispatchThread }
        runBlocking(Dispatchers.IO) {
            source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(engineCapabilities = engineOfLua54))
        }

        val replacement = Disposer.newDisposable()
        try {
            project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, FakeXMakeCatalogSource(), replacement)
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            assertTrue("the queued engine change belongs to the previous provider", engineChangesOnEdt.isEmpty())
            source.recordApiSuccess(source.nextApiGeneration(), XMakeApis())
            source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(engineCapabilities = engineOfLua54))
            assertTrue("the replaced service cannot change the project's dialect", engineChangesOnEdt.isEmpty())
        } finally {
            Disposer.dispose(replacement)
        }

        assertSame(source, project.service<XMakeCatalogSource>())
        source.requestRefresh()
        awaitRefreshSettled()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertTrue(source.editorsShowNoXmake())
        assertEquals("losing the toolkit withdraws the engine once", listOf(true), engineChangesOnEdt.toList())
    }

    fun testARefreshEndsByTellingItsListeners() {
        installProjectCatalog()
        source.requestRefresh()
        awaitRefreshSettled()
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(xmakeVersion = "xmake of this test"))
        val told = ConcurrentLinkedQueue<String>()
        project.messageBus.connect(testRootDisposable).subscribe(
            XMakeCatalogRefreshed.TOPIC,
            XMakeCatalogRefreshed.Listener { told += source.lastRefreshResult() },
        )

        source.requestRefresh()
        val expected =
            "Last refresh failed (no build profile selects an xmake); the previous answer is still in use."
        val deadline = System.currentTimeMillis() + 10_000
        while (expected !in told && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }

        assertTrue(expected in told)
        assertTrue(source.editorsShowNoXmake())
        assertEquals(expected, source.lastRefreshResult())
    }

    /** xmake registers `option.add_includedirs` and `toolchain.add_linkdirs` with two types and
     *  picks one per run, because the language loaders declare them differently. The catalog
     *  must not read that as an
     *  answer that changed: the registration keeps its name and provider, and its type is left
     *  unnamed, so neither a rebuild nor an engine reparse follows a coin flip. */
    fun testAnApiTypeXmakeFlipsFromRunToRunIsNoNewAnswer() {
        fun catalog(type: String) = XMakeApis(
            descriptionScopeApis = listOf("option.add_includedirs"),
            runtimeApiRegistrations = listOf(
                XMakeRuntimeApiRegistration("option.add_includedirs", "interpreter.api_definitions", type),
            ),
        )
        source.recordApiSuccess(source.nextApiGeneration(), catalog("paths"))
        val first = source.apiCatalog()

        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), catalog("values")))

        assertSame(first, source.apiCatalog())
        val registration = (first as CatalogSnapshot.Ready).value.runtimeApiRegistrations.single()
        assertEquals("option.add_includedirs", registration.name.value)
        assertEquals("interpreter.api_definitions", registration.provider)
        assertEquals("", registration.apiType)
    }

    private fun assertFailureKind(
        expected: XMakeCatalogRefreshFailureKind,
        result: XMakeCatalogDecodeResult<*>,
    ) {
        assertTrue(result is XMakeCatalogDecodeResult.Failure)
        assertEquals(expected, (result as XMakeCatalogDecodeResult.Failure).kind)
    }

    // -- dump v2 exporter (bundled scripts/xmake-api-dump-v2.lua) --

    /** Seven required lists. Older dumps have no separate list of callable modules. */
    private val emptyApiLists = """
        {
          "description_builtin_apis": [],
          "description_builtin_module_apis": [],
          "script_instance_apis": [],
          "script_extension_module_apis": [],
          "description_scope_apis": [],
          "script_builtin_apis": [],
          "script_builtin_module_apis": []
        }
    """.trimIndent()

    private fun dumpPayload(
        apis: String,
        params: String = "{}",
        registrations: String = "[]",
        rootRegistrations: String? = null,
        schemaVersion: String = "2",
        version: String = "\"xmake v3.1.2+\"",
        sources: String = """{"official_apis_list": {"ok": true, "elapsed_sec": 0.4}}""",
        policies: String? = null,
        descriptionFiles: String? = null,
        errors: String = "[]",
    ): String =
        """
        {
          "schema_version": $schemaVersion,
          "sources": $sources,
          "apis": $apis,
          "params": $params,
          "runtime_api_registrations": $registrations,
          ${rootRegistrations?.let { "\"root_api_registrations\": $it," }.orEmpty()}
          ${policies?.let { "\"policies\": $it," }.orEmpty()}
          ${descriptionFiles?.let { "\"description_files\": $it," }.orEmpty()}
          "xmake_version": $version,
          "total_api_entries": 2,
          "total_param_entries": 1,
          "errors": $errors,
          "elapsed_sec": 0.7
        }
        """.trimIndent()

    /** The policies of two real xmake installations as their dumps carry them: 3.1.2, and the
     *  2.8.7 whose `xmake show -l policies` has no JSON form. */
    fun testDumpDecoderReadsThePoliciesXmakeDefines() {
        val recordings = listOf("xmake_policies_v3_1_2.json" to 84, "xmake_policies_v2_8_7.json" to 47)

        for ((recording, count) in recordings) {
            val recorded = requireNotNull(javaClass.getResource("/testData/$recording")) { "$recording not found in testData" }
            val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
                dumpPayload(apis = emptyApiLists, policies = recorded.readText()),
            )

            val policies = (decoded as XMakeCatalogDecodeResult.Success).value.policies
            assertEquals(count, policies?.size)
            assertEquals("build.across_targets_in_parallel", policies?.first()?.name)
        }
    }

    fun testDumpDecoderKeepsTheDefaultXmakeDeclares() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(
                apis = emptyApiLists,
                policies = """[{"name": "a", "default": false}, {"name": "b", "default": "3.0"}, {"name": "c"}]""",
            ),
        )

        val policies = (decoded as XMakeCatalogDecodeResult.Success).value.policies
        assertEquals(JsonPrimitive(false), policies?.get(0)?.defaultValue)
        assertEquals(JsonPrimitive("3.0"), policies?.get(1)?.defaultValue)
        assertNull(policies?.get(2)?.defaultValue)
    }

    /** The interpreter root registry and the source statuses travel with the dump: the editor
     *  gates its source-verified fallbacks on them, so the xmake binary in use decides what is
     *  still callable, whatever its version or install layout. */
    fun testDumpDecoderReadsTheRootRegistryAndTheSourceStatuses() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(
                apis = emptyApiLists,
                registrations = """[{"api_type": "values", "name": "set_project", "provider": "project.apis"}]""",
                sources = """{"official_apis_list": {"ok": true}, "runtime_api_registrations": {"ok": false}}""",
                rootRegistrations = """["add_subdirs", "includes", "add_subfiles"]""",
            ),
        )

        val apis = (decoded as XMakeCatalogDecodeResult.Success).value
        assertEquals(listOf("add_subdirs", "includes", "add_subfiles"), apis.rootApiRegistrations)
        assertEquals(mapOf("official_apis_list" to true, "runtime_api_registrations" to false), apis.sourcesOk)
    }

    /** The dump records what its sources failed at, `source: message`; the decoder keeps it,
     *  so that a refresh can tell which parts of its answer are missing. */
    fun testDumpDecoderReadsWhatTheDumpRecordedAsFailed() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(
                apis = emptyApiLists,
                errors = """["api_list_consistency: the official list names 1 API(s) the interpreter registers nowhere: target.set_x"]""",
            ),
        )

        assertEquals(
            listOf("api_list_consistency: the official list names 1 API(s) the interpreter registers nowhere: target.set_x"),
            (decoded as XMakeCatalogDecodeResult.Success).value.errors,
        )
        assertTrue((XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = emptyApiLists)) as XMakeCatalogDecodeResult.Success).value.errors.isEmpty())
    }

    /** A dump whose sources partly failed is still an answer; the settings page says that it
     *  is incomplete and what is missing from it. */
    fun testARefreshWhoseSourcesPartlyFailedIsToldAsIncomplete() {
        source.recordApiSuccess(
            source.nextApiGeneration(),
            XMakeApis(xmakeVersion = "xmake v3.1.2+", errors = listOf("policies: no module answers", "api_list_consistency: target.set_x")),
        )

        assertEquals(
            "Last refresh: OK, xmake v3.1.2+; the xmake in use answered incompletely: policies: no module answers; api_list_consistency: target.set_x.",
            source.lastRefreshResult(),
        )
    }

    fun testDumpDecoderNamesNoRootRegistryWhenTheDumpCarriesNone() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = emptyApiLists))

        val apis = (decoded as XMakeCatalogDecodeResult.Success).value
        assertTrue(apis.rootApiRegistrations.isEmpty())
        assertTrue(apis.sourcesOk.containsKey("official_apis_list"))
    }

    fun testDumpDecoderNamesNoPoliciesWhenTheDumpCarriesNone() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = emptyApiLists))

        assertNull((decoded as XMakeCatalogDecodeResult.Success).value.policies)
    }

    fun testDumpDecoderRejectsPoliciesOfAnotherShape() {
        assertFailureKind(
            XMakeCatalogRefreshFailureKind.SCHEMA,
            XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = emptyApiLists, policies = """{"name": "a"}""")),
        )
    }

    fun testDumpDecoderToleratesUnknownPolicyFields() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(apis = emptyApiLists, policies = """[{"name": "a", "unknown": 1}]"""),
        )

        val policies = (decoded as XMakeCatalogDecodeResult.Success).value.policies
        assertEquals(listOf("a"), policies?.map { it.name })
    }

    /** The description files of two real xmake installations as their dumps carry them, for a
     *  project whose root includes a file of another name and a directory: the root, what both
     *  includes reach, and the file of the installation that `@builtin/xpack` is. */
    fun testDumpDecoderReadsTheDescriptionFilesXmakeLoaded() {
        val recordings = listOf(
            "xmake_description_files_v3_1_2.json" to listOf(
                "C:\\Program Files\\xmake\\includes\\xpack\\xmake.lua",
                "E:\\xmake-record-20261206\\projects\\good\\cfg\\settings.lua",
                "E:\\xmake-record-20261206\\projects\\good\\sub\\xmake.lua",
                "E:\\xmake-record-20261206\\projects\\good\\xmake.lua",
            ),
            "xmake_description_files_v2_8_7.json" to listOf(
                "/home/jacky/xmake-audit-descfiles-20261206/projects/good/cfg/settings.lua",
                "/home/jacky/xmake-audit-descfiles-20261206/projects/good/sub/xmake.lua",
                "/home/jacky/xmake-audit-descfiles-20261206/projects/good/xmake.lua",
                "/usr/share/xmake/includes/xpack/xmake.lua",
            ),
        )

        for ((recording, loaded) in recordings) {
            val recorded = requireNotNull(javaClass.getResource("/testData/$recording")) { "$recording not found in testData" }
            val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
                dumpPayload(apis = emptyApiLists, descriptionFiles = recorded.readText()),
            )

            assertEquals(loaded, (decoded as XMakeCatalogDecodeResult.Success).value.descriptionFiles)
        }
    }

    fun testDumpDecoderNamesNoDescriptionFilesWhenTheDumpCarriesNone() {
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = emptyApiLists))

        assertEquals(emptyList<String>(), (decoded as XMakeCatalogDecodeResult.Success).value.descriptionFiles)
    }

    /** The description files reach the catalog as this machine spells them: an xmake in WSL
     *  names them under its mount. A file this machine cannot place is left out. */
    fun testTheDescriptionFilesAreServedAsThisMachineSpellsThem() {
        val distribution = object : WSLDistribution("Ubuntu") {
            override fun getWindowsPath(wslPath: String): String = "\\\\wsl.localhost\\Ubuntu" + wslPath.replace('/', '\\')
        }
        val wsl = Toolkit(name = "wsl-xmake", host = ToolkitHost.wsl(distribution), path = "/usr/local/bin/xmake")
        val wslAnswer = XMakeApis(descriptionFiles = listOf("/mnt/c/Proj/xmake.lua", "/mnt/c/Proj/cfg/settings.lua"))
            .withLocalPaths(RemotePathMapper.forToolkit(wsl, "/mnt/c/Proj", project))

        source.recordApiSuccess(source.nextApiGeneration(), wslAnswer)

        val environment = (source.apiCatalog() as CatalogSnapshot.Ready).value.environment
        assertEquals(
            listOf("\\\\wsl.localhost\\Ubuntu\\mnt\\c\\Proj\\xmake.lua", "\\\\wsl.localhost\\Ubuntu\\mnt\\c\\Proj\\cfg\\settings.lua"),
            environment.descriptionFiles,
        )

        val picky = RemotePathMapper { path -> path.toString().takeIf { it.endsWith("xmake.lua") }?.let(Path::of) }
        assertEquals(
            listOf("C:\\Proj\\xmake.lua"),
            XMakeApis(descriptionFiles = listOf("C:\\Proj\\xmake.lua", "C:\\Proj\\cfg\\settings.lua")).withLocalPaths(picky).descriptionFiles,
        )
    }

    fun testOtherDescriptionFilesAreAnotherAnswer() {
        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis()))
        assertFalse(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis()))
        assertTrue(source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(descriptionFiles = listOf("C:\\Proj\\xmake.lua"))))
    }

    fun testDumpOutputParsingFramesTheJsonAndRejectsBrokenRuns() {
        val framed = XMakeApiDumpExporter.parseOutput(
            "noise\nDUMP_V2_LEN 2\n{}\ntrailing diagnostics\n",
        )
        assertTrue(framed is XMakeCatalogDecodeResult.Success)
        assertEquals("{}", (framed as XMakeCatalogDecodeResult.Success).value)

        // A project script printing a line of our own framing first must not be taken for the
        // dump: the plugin reads the frame xmake printed last, not the first one.
        val projectPrintedOne = XMakeApiDumpExporter.parseOutput(
            listOf("DUMP_V2_LEN 99", "printed by the project", "DUMP_V2_LEN 2", "{}", "").joinToString("\n"),
        )
        assertTrue(projectPrintedOne is XMakeCatalogDecodeResult.Success)
        assertEquals("{}", (projectPrintedOne as XMakeCatalogDecodeResult.Success).value)

        // The declared length counts bytes: `é` takes two in UTF-8. A directory with such a name
        // in the dump makes the JSON longer in bytes than in characters, and that many
        // characters from the prefix would run past the line into the diagnostics after it.
        val notAscii = XMakeApiDumpExporter.parseOutput("DUMP_V2_LEN 11\n[\"é\",\"é\"]\nwarning: x\n")
        assertTrue(notAscii is XMakeCatalogDecodeResult.Success)
        assertEquals("[\"é\",\"é\"]", (notAscii as XMakeCatalogDecodeResult.Success).value)

        // The Windows xmake writes every line of its stdout with a "\r\n"; the IDE's process
        // reader drops the "\r" before a "\n", a redirected file keeps it.
        val windows = XMakeApiDumpExporter.parseOutput(
            "noise\r\nDUMP_V2_LEN 2\r\n{}\r\ntrailing diagnostics\r\n",
        )
        assertTrue(windows is XMakeCatalogDecodeResult.Success)
        assertEquals("{}", (windows as XMakeCatalogDecodeResult.Success).value)

        assertFailureKind(
            XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT,
            XMakeApiDumpExporter.parseOutput("DUMP_V2_LEN 999\n{}"),
        )
        assertFailureKind(
            XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT,
            XMakeApiDumpExporter.parseOutput("ENCODE_ERROR failed"),
        )
        assertFailureKind(
            XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT,
            XMakeApiDumpExporter.parseOutput("no frame at all"),
        )
    }

    /** Files parsed as the newest Lua until xmake answers parse again once it answers with
     *  another engine. */
    /** Files parse by the engine xmake reports: another answer than the last goes through the
     *  catalog's port, and an answer with the same engine stays unsaid. */
    fun testAnnouncesAnotherEngineThroughTheCatalogsPort() {
        var changes = 0
        installProjectCatalog { changes++ }
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(engineCapabilities = engineOfLua54))
        val changesSoFar = changes

        assertTrue(
            source.recordApiSuccess(
                source.nextApiGeneration(),
                XMakeApis(engineCapabilities = XMakeEngineCapabilities(gotoAndLabels = true)),
            ),
        )

        assertEquals(changesSoFar + 1, changes)
    }

    fun testStaysQuietWhileXmakeKeepsReportingItsEngine() {
        var changes = 0
        installProjectCatalog { changes++ }
        source.recordApiSuccess(source.nextApiGeneration(), XMakeApis(engineCapabilities = engineOfLua54))
        val changesSoFar = changes

        assertTrue(
            source.recordApiSuccess(
                source.nextApiGeneration(),
                XMakeApis(engineCapabilities = engineOfLua54, xmakeVersion = "3.0.8"),
            ),
        )

        assertEquals(changesSoFar, changes)
    }

    /** What a xmake engine compiling Lua 5.4 answers. */
    private val engineOfLua54 = XMakeEngineCapabilities(
        integerDivision = true,
        bitwise = true,
        gotoAndLabels = true,
        attributes = true,
    )

    fun testRecordedDumpSeparatesCallableModulesFromExtensionFunctions() {
        val legacy = requireNotNull(javaClass.getResource("/testData/$XMAKE_APIS_FIXTURE_V3_1_2_NAME"))
        val combined = Json.decodeFromString<XMakeApis>(legacy.readText())
        val recording = requireNotNull(javaClass.getResource("/testData/xmake_api_dump_v2_v3_1_2.json"))
        val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(recording.readText())
        val dump = (decoded as XMakeCatalogDecodeResult.Success).value
        val functions = dump.scriptExtensionModuleApis
        val modules = dump.scriptCallableModuleApis

        assertEquals(585, functions.size)
        assertEquals(223, modules.size)
        assertTrue("core.base.json.encode" in functions)
        assertTrue("target.action.install" in modules)
        assertTrue(functions.intersect(modules.toSet()).isEmpty())
        assertEquals(combined.scriptExtensionModuleApis.sorted(), (functions + modules).sorted())
        val catalog = dump.toApiCatalog()
        assertEquals(functions.sorted(), catalog.scriptExtensionModuleApis.map { it.value })
        assertEquals(modules.sorted(), catalog.scriptCallableModuleApis.map { it.value })
    }

    fun testDumpDecoderExtractsApisRegistrationsAndSignatures() {
        val apis = """
        {
          "description_builtin_apis": ["set_project"],
          "description_builtin_module_apis": [],
          "script_instance_apis": ["target:name"],
          "script_extension_module_apis": [],
          "description_scope_apis": ["target"],
          "script_builtin_apis": ["print"],
          "script_builtin_module_apis": ["os.cp"]
        }
        """.trimIndent()
        val params = """
        {
          "target:name": {"nparams": 0, "vararg": false, "params": [], "cfunc": false},
          "os.cp": {"nparams": 3, "vararg": false, "params": ["srcpath", "dstpath", "opt"], "cfunc": false},
          "os.time": {"nparams": 0, "vararg": true, "params": [], "cfunc": true}
        }
        """.trimIndent()
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(
                apis = apis,
                params = params,
                registrations = """[{"name": "rule", "provider": "project.apis", "api_type": "rule"}]""",
            ),
        )

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        val apis2 = (result as XMakeCatalogDecodeResult.Success).value
        assertEquals(listOf("set_project"), apis2.descriptionBuiltinApis)
        assertEquals(listOf("target:name"), apis2.scriptInstanceApis)
        assertEquals(1, apis2.runtimeApiRegistrations.size)
        assertEquals("xmake v3.1.2+", apis2.xmakeVersion)
        assertEquals(3, apis2.signatures.size)
        val cp = apis2.signatures.getValue("os.cp")
        assertEquals(listOf("srcpath", "dstpath", "opt"), cp.params)
        assertFalse(cp.cfunc)
        val time = apis2.signatures.getValue("os.time")
        assertTrue(time.cfunc)
        assertTrue(time.isVararg)

        // A version xmake states as JSON null is no version, not the word "null": the docs
        // baseline is then not met, rather than compared against a string that never parses.
        val noVersion = dumpPayload(apis = apis, version = "null")
        assertNull((XMakeApiDumpExporter.decodeXMakeApiDumpPayload(noVersion) as XMakeCatalogDecodeResult.Success).value.xmakeVersion)
    }

    fun testDumpDecoderExtractsValueEnumerationsAndStaysQuietWithoutThem() {
        val apis = """
        {
          "description_builtin_apis": [],
          "description_builtin_module_apis": [],
          "script_instance_apis": [],
          "script_extension_module_apis": [],
          "description_scope_apis": [],
          "script_builtin_apis": [],
          "script_builtin_module_apis": []
        }
        """.trimIndent()
        val payload = dumpPayload(apis = apis).dropLast(1) + """,
          "value_enumerations": {
            "platforms": ["windows", "linux"],
            "archs": ["x86_64", "arm64"],
            "modes": ["debug", "release"],
            "toolchains": ["clang"],
            "tools": ["gcc", "cl"],
            "runtimes": ["MT", "MD", "MDd"]
          },
          "builtin_rules": ["c++.build", "mode.debug"]
        }"""
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload)

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        val decoded = (result as XMakeCatalogDecodeResult.Success).value
        assertEquals(listOf("windows", "linux"), decoded.platforms)
        assertEquals(listOf("x86_64", "arm64"), decoded.archs)
        assertEquals(listOf("debug", "release"), decoded.modes)
        assertEquals(listOf("clang"), decoded.toolchains)
        assertEquals(listOf("gcc", "cl"), decoded.tools)
        assertEquals(listOf("MT", "MD", "MDd"), decoded.runtimes)
        assertEquals(listOf("c++.build", "mode.debug"), decoded.builtinRules)

        val older = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = apis))
        assertTrue(older is XMakeCatalogDecodeResult.Success)
        val quiet = (older as XMakeCatalogDecodeResult.Success).value
        assertTrue(quiet.platforms.isEmpty())
        assertTrue(quiet.runtimes.isEmpty())
        assertTrue(quiet.builtinRules.isEmpty())
        assertTrue(quiet.apiValueChecks.isEmpty())
        assertNull(quiet.engineCapabilities)
        assertNull(quiet.installLayout)
        assertTrue(quiet.projectScopeKinds.isEmpty())
        assertNull(quiet.projectDescriptionLoaded)
    }

    fun testDumpDecoderReadsTheEngineTheInstallationAndTheScopeKinds() {
        val payload = dumpPayload(apis = emptyApiLists, version = "\"xmake v3.1.2+HEAD.5d21e9daf\"").dropLast(1) + """,
          "engine_capabilities": {
            "integer_division": true, "bitwise": true, "goto_and_labels": true,
            "attributes": true, "global_declarations": true, "named_vararg": true,
            "global_as_name": true
          },
          "install_layout": {
            "program_directory": "C:/Program Files/xmake",
            "program_file": "C:/Program Files/xmake/xmake.exe",
            "global_directory": "C:/Users/u/.xmake",
            "builtin_includes_directory": "C:/Program Files/xmake/includes",
            "module_directories": ["C:/Program Files/xmake/modules", "C:/Users/u/.xmake/modules"]
          },
          "project_scope_kinds": ["rule", "target", "xpack", "target"],
          "project_description_loaded": true
        }"""
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload)

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        val decoded = (result as XMakeCatalogDecodeResult.Success).value
        assertEquals(
            XMakeEngineCapabilities(
                integerDivision = true,
                bitwise = true,
                gotoAndLabels = true,
                attributes = true,
                globalDeclarations = true,
                namedVararg = true,
                globalAsName = true,
            ),
            decoded.engineCapabilities,
        )
        assertEquals(
            XMakeInstallLayout(
                programDirectory = "C:/Program Files/xmake",
                programFile = "C:/Program Files/xmake/xmake.exe",
                globalDirectory = "C:/Users/u/.xmake",
                builtinIncludesDirectory = "C:/Program Files/xmake/includes",
                moduleDirectories = listOf("C:/Program Files/xmake/modules", "C:/Users/u/.xmake/modules"),
            ),
            decoded.installLayout,
        )
        assertEquals(listOf("rule", "target", "xpack", "target"), decoded.projectScopeKinds)
        assertEquals(true, decoded.projectDescriptionLoaded)

        val catalog = decoded.toApiCatalog()
        assertEquals("xmake v3.1.2+HEAD.5d21e9daf", catalog.environment.xmakeVersion)
        assertEquals(
            XMakeEngineCapabilitiesFact(
                integerDivision = true,
                bitwise = true,
                gotoAndLabels = true,
                attributes = true,
                globalDeclarations = true,
                namedVararg = true,
                globalAsName = true,
            ),
            catalog.environment.engine,
        )
        assertEquals(
            XMakeInstallLayoutFact(
                programDirectory = "C:/Program Files/xmake",
                programFile = "C:/Program Files/xmake/xmake.exe",
                globalDirectory = "C:/Users/u/.xmake",
                builtinIncludesDirectory = "C:/Program Files/xmake/includes",
                moduleDirectories = listOf("C:/Program Files/xmake/modules", "C:/Users/u/.xmake/modules"),
            ),
            catalog.environment.installation,
        )
        assertEquals(listOf("rule", "target", "xpack"), catalog.environment.projectScopeKinds)
        assertEquals(true, catalog.environment.projectDescriptionLoaded)

        // A line the engine rejects leaves its capability out; a field of another shape is no answer.
        val rejects = dumpPayload(apis = emptyApiLists).dropLast(1) + """,
          "engine_capabilities": {"integer_division": false, "bitwise": true, "attributes": "yes",
                                 "global_declarations": true, "global_as_name": false},
          "install_layout": [],
          "project_scope_kinds": {"rule": ["target"]},
          "project_description_loaded": false
        }"""
        val partial = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(rejects)
        assertTrue(partial is XMakeCatalogDecodeResult.Success)
        val older = (partial as XMakeCatalogDecodeResult.Success).value
        val engine = requireNotNull(older.engineCapabilities)
        assertFalse(engine.integerDivision)
        assertTrue(engine.bitwise)
        assertFalse(engine.attributes)
        assertTrue(engine.globalDeclarations)
        assertFalse(engine.namedVararg)
        assertFalse(engine.globalAsName)
        assertNull(older.installLayout)
        assertTrue(older.projectScopeKinds.isEmpty())
        assertEquals(false, older.projectDescriptionLoaded)
    }

    fun testDumpDecoderExtractsTheValuesXmakesCheckersAccept() {
        val apis = """
        {
          "description_builtin_apis": [],
          "description_builtin_module_apis": [],
          "script_instance_apis": [],
          "script_extension_module_apis": [],
          "description_scope_apis": [],
          "script_builtin_apis": [],
          "script_builtin_module_apis": []
        }
        """.trimIndent()
        // An empty Lua table arrives as `{}`: xmake's encoder cannot tell an
        // empty list from an empty object.
        val payload = dumpPayload(apis = apis).dropLast(1) + """,
          "api_value_checks": [
            {"scope": "target", "api": "kind", "values": ["binary", "static"], "windows_cl_values": {}},
            {"scope": "target", "api": "symbols", "values": ["debug"], "windows_cl_values": ["edit"]},
            {"scope": "target"}
          ]
        }"""
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload)

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        val checks = (result as XMakeCatalogDecodeResult.Success).value.apiValueChecks
        assertEquals(listOf("target.kind", "target.symbols"), checks.map { "${it.scope}.${it.api}" })
        assertEquals(listOf("binary", "static"), checks.first { it.api == "kind" }.values)
        assertTrue(checks.first { it.api == "kind" }.windowsClValues.isEmpty())
        assertEquals(listOf("edit"), checks.first { it.api == "symbols" }.windowsClValues)
    }

    fun testDumpDecoderToleratesSupersetKeysAndRejectsBrokenSchema() {
        val tolerantApis = """
        {
          "description_builtin_apis": [],
          "description_builtin_module_apis": [],
          "script_instance_apis": [],
          "script_extension_module_apis": [],
          "description_scope_apis": [],
          "script_builtin_apis": [],
          "script_builtin_module_apis": [],
          "future_new_key": []
        }
        """.trimIndent()
        val tolerant = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpPayload(apis = tolerantApis))
        assertTrue(tolerant is XMakeCatalogDecodeResult.Success)

        assertFailureKind(
            XMakeCatalogRefreshFailureKind.SCHEMA,
            XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
                dumpPayload(apis = "[]", schemaVersion = "2"),
            ),
        )
        assertFailureKind(
            XMakeCatalogRefreshFailureKind.SCHEMA,
            XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
                dumpPayload(apis = "{}", schemaVersion = "1"),
            ),
        )
        val wrongValue = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            dumpPayload(
                apis = """
                {
                  "description_builtin_apis": [1],
                  "description_builtin_module_apis": [],
                  "script_instance_apis": [],
                  "script_extension_module_apis": [],
                  "description_scope_apis": [],
                  "script_builtin_apis": [],
                  "script_builtin_module_apis": []
                }
                """.trimIndent(),
            ),
        )
        assertFailureKind(XMakeCatalogRefreshFailureKind.SCHEMA, wrongValue)
    }

    /** An xmake that could not enumerate either list did not answer with an empty catalog: it
     *  answered with nothing. The failure keeps the previous catalog instead of replacing it. */
    fun testADumpThatEnumeratedNoListIsNoAnswer() {
        val bothFailed = dumpPayload(
            apis = "{}",
            sources = """
                {
                  "official_apis_list": {"ok": false, "elapsed_sec": 0.01},
                  "raw_apis_list": {"ok": false, "elapsed_sec": 0.01}
                }
            """.trimIndent(),
        )
        assertFailureKind(
            XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT,
            XMakeApiDumpExporter.decodeXMakeApiDumpPayload(bothFailed),
        )

        // One source that answered is an answer, even when the list it gave is empty.
        val oneAnswered = dumpPayload(
            apis = emptyApiLists,
            sources = """
                {
                  "official_apis_list": {"ok": false, "elapsed_sec": 0.01},
                  "raw_apis_list": {"ok": true, "elapsed_sec": 0.02}
                }
            """.trimIndent(),
        )
        assertTrue(XMakeApiDumpExporter.decodeXMakeApiDumpPayload(oneAnswered) is XMakeCatalogDecodeResult.Success)
    }

    /** The API surface is all or nothing: a dump that names only some of the lists names no
     *  API, so that no name is judged against half a catalog, while what xmake says of itself
     *  is kept. A list that is there but of another shape is a broken dump. */
    fun testADumpWithoutEveryApiListNamesNoApiAndKeepsWhatXmakeSaysOfItself() {
        val partials = listOf(
            "{}",
            """{"description_scope_apis": ["target.set_kind"], "script_instance_apis": ["target:name"]}""",
        )
        for (apis in partials) {
            val payload = dumpPayload(apis = apis, version = "\"xmake v2.8.7+20240401\"").dropLast(1) + """,
          "engine_capabilities": {
            "integer_division": true, "bitwise": true, "goto_and_labels": true, "attributes": true,
            "global_declarations": false, "named_vararg": false, "global_as_name": true
          },
          "install_layout": {
            "program_directory": "/usr/share/xmake",
            "module_directories": ["/usr/share/xmake/modules"]
          },
          "project_scope_kinds": ["option", "target", "xpack"],
          "project_description_loaded": true
        }"""
            val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload)

            assertTrue(apis, result is XMakeCatalogDecodeResult.Success)
            val decoded = (result as XMakeCatalogDecodeResult.Success).value
            assertTrue(apis, decoded.descriptionBuiltinApis.isEmpty())
            assertTrue(apis, decoded.descriptionBuiltinModuleApis.isEmpty())
            assertTrue(apis, decoded.descriptionScopeApis.isEmpty())
            assertTrue(apis, decoded.scriptBuiltinApis.isEmpty())
            assertTrue(apis, decoded.scriptBuiltinModuleApis.isEmpty())
            assertTrue(apis, decoded.scriptExtensionModuleApis.isEmpty())
            assertTrue(apis, decoded.scriptCallableModuleApis.isEmpty())
            assertTrue(apis, decoded.scriptInstanceApis.isEmpty())
            assertEquals(
                XMakeEngineCapabilities(
                    integerDivision = true,
                    bitwise = true,
                    gotoAndLabels = true,
                    attributes = true,
                    globalDeclarations = false,
                    namedVararg = false,
                    globalAsName = true,
                ),
                decoded.engineCapabilities,
            )
            assertEquals(listOf("/usr/share/xmake/modules"), decoded.installLayout?.moduleDirectories)
            assertEquals(listOf("option", "target", "xpack"), decoded.projectScopeKinds)
            assertFalse(decoded.toApiCatalog().knowsAnyApi)
        }

        assertFailureKind(
            XMakeCatalogRefreshFailureKind.SCHEMA,
            XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
                dumpPayload(
                    apis = """{"description_scope_apis": ["target.set_kind"], "script_instance_apis": [1]}""",
                ),
            ),
        )
    }

    fun testInstallLayoutMapsWslPathsAndDropsUnmappableAndSshPaths() {
        val rawLayout = XMakeInstallLayout(
            programDirectory = "/usr/local/share/xmake",
            programFile = "/usr/local/bin/xmake",
            globalDirectory = "/home/dev/.xmake",
            builtinIncludesDirectory = "/usr/local/share/xmake/includes",
            moduleDirectories = listOf(
                "/home/dev/.xmake/modules",
                "/usr/local/share/xmake/modules",
                "/unmapped/modules",
                "/usr/local/share/xmake/core/sandbox/modules/import",
            ),
        )
        val distribution = object : WSLDistribution("Ubuntu") {
            override fun getWindowsPath(wslPath: String): String {
                if (wslPath == "/unmapped/modules") error("unmappable")
                return "\\\\wsl.localhost\\Ubuntu" + wslPath.replace('/', '\\')
            }
        }
        val wslToolkit = Toolkit(
            name = "wsl-xmake",
            host = ToolkitHost.wsl(distribution),
            path = "/usr/local/bin/xmake",
        )
        val wslMapped = XMakeApis(installLayout = rawLayout)
            .withLocalPaths(RemotePathMapper.forToolkit(wslToolkit, "", project))
            .installLayout

        assertEquals(
            XMakeInstallLayout(
                programDirectory = "\\\\wsl.localhost\\Ubuntu\\usr\\local\\share\\xmake",
                programFile = "\\\\wsl.localhost\\Ubuntu\\usr\\local\\bin\\xmake",
                globalDirectory = "\\\\wsl.localhost\\Ubuntu\\home\\dev\\.xmake",
                builtinIncludesDirectory = "\\\\wsl.localhost\\Ubuntu\\usr\\local\\share\\xmake\\includes",
                moduleDirectories = listOf(
                    "\\\\wsl.localhost\\Ubuntu\\home\\dev\\.xmake\\modules",
                    "\\\\wsl.localhost\\Ubuntu\\usr\\local\\share\\xmake\\modules",
                    "\\\\wsl.localhost\\Ubuntu\\usr\\local\\share\\xmake\\core\\sandbox\\modules\\import",
                ),
            ),
            wslMapped,
        )

        val sshToolkit = Toolkit(
            name = "ssh-xmake",
            host = ToolkitHost(ToolkitHostType.SSH, "dev@host:22"),
            path = "/usr/local/bin/xmake",
        )
        val sshMapped = XMakeApis(installLayout = rawLayout)
            .withLocalPaths(RemotePathMapper.forToolkit(sshToolkit, "/home/dev/project", project))
            .installLayout

        assertEquals(XMakeInstallLayout(), sshMapped)

        val partialMapper = RemotePathMapper { path ->
            if (path.toString().contains("modules")) Path.of("C:\\mapped\\modules") else null
        }
        val invalidAndPartial = XMakeInstallLayout(
            programDirectory = "/bad:path",
            moduleDirectories = listOf("", "/good/modules", "/skip/other"),
        ).toLocal(partialMapper)
        assertEquals("", invalidAndPartial.programDirectory)
        assertEquals(listOf("C:\\mapped\\modules"), invalidAndPartial.moduleDirectories)
    }

}
