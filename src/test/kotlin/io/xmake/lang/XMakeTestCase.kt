package io.xmake.lang

import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.lang.test.dsl.IdeCodeScenario
import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.analysis.modules.ModuleSearchFilesystemPaths
import io.xmake.lang.xmake.analysis.modules.XMakeModuleSearchEnvironment
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.language.ProjectLuaDialect
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.luaDialect
import io.xmake.project.language.XMakeApiValueCheck
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakePolicies
import io.xmake.project.language.XMakeRuntimeApiRegistration
import java.io.File
import java.nio.file.Files
import java.util.logging.Logger
import kotlinx.serialization.json.Json

abstract class XMakeTestCase : BasePlatformTestCase() {

    companion object {
        private val Json = Json { ignoreUnknownKeys = true }
        private val Log = Logger.getLogger(XMakeTestCase::class.java.name)
    }

    override fun getTestDataPath(): String {
        val resource = javaClass.getResource("/testData")
        requireNotNull(resource) { "testData directory not found in classpath" }
        return File(resource.toURI()).absolutePath
    }

    override fun getBasePath(): String = "testData"

    override fun setUp() {
        super.setUp()
        // CLion 2026.1 Radler first-run setup enables this after the fixture settings snapshot.
        CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO = false
        VfsRootAccess.allowRootAccess(testRootDisposable, *xmakeDirectoriesForTests())
        loadXMakeApis()
    }

    private fun xmakeDirectoriesForTests(): Array<String> = buildList<String> {
        XMakeModuleSearchEnvironment.environmentRoots.mapNotNullTo(this) { it.localPath }
        val installation = XMakeModuleSearchEnvironment.findXMakeDirectory()
        if (installation != null) {
            add(ModuleSearchFilesystemPaths.pathOf(installation, "includes"))
        }
    }.toTypedArray()

    override fun tearDown() {
        try {
            // The fixture project is shared across test classes.
            project.luaDialect.loadState(ProjectLuaDialect.State())
        } finally {
            super.tearDown()
        }
    }

    protected fun loadXMakeApis() {
        try {
            installCatalogFixtures(recordedApis(), loadXMakePolicies())
        } catch (e: Exception) {
            Log.severe("Failed to load XMake APIs: ${e.message}")
            error("Failed to load XMake APIs: ${e.message}")
        }
    }

    private fun recordedApis(): XMakeApis {
        val jsonFile = File(testDataPath, XMAKE_APIS_FIXTURE_NAME)
        require(jsonFile.exists()) { "$XMAKE_APIS_FIXTURE_NAME not found at $testDataPath" }
        val apis = Json.decodeFromString<XMakeApis>(jsonFile.readText())
        return apis.copy(
            xmakeVersion = DocumentedSignatures.baselineVersion,
            projectDescriptionLoaded = apis.projectDescriptionLoaded ?: true,
        )
    }

    private fun loadXMakePolicies(): XMakePolicies {
        val jsonFile = File(testDataPath, XMAKE_POLICIES_FIXTURE_NAME)
        require(jsonFile.exists()) { "$XMAKE_POLICIES_FIXTURE_NAME not found at $testDataPath" }
        return Json.decodeFromString<XMakePolicies>(jsonFile.readText())
    }

    protected fun recordedApis(transform: (XMakeApis) -> XMakeApis = { it }): XMakeApis = transform(recordedApis())

    private val catalogSource: FakeXMakeCatalogSource
        get() = project.service<XMakeCatalogSource>() as? FakeXMakeCatalogSource
            ?: error("XMakeTestCase API fixture requires FakeXMakeCatalogSource")

    protected fun publishXMakeApis(apis: XMakeApis) {
        catalogSource.publishApi(apis.toTestCatalog())
    }

    /** Registers cleanup with the fixture, including when a test fails. */
    protected fun temporaryDirectory(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { directory ->
            Disposer.register(testRootDisposable) { directory.deleteRecursively() }
        }

    /** Installs [files] relative to a temporary Xmake program directory and publishes its import paths. */
    protected fun publishInstallation(vararg files: Pair<String, String>): File {
        val source = catalogSource
        val current = (source.apiCatalog() as? CatalogSnapshot.Ready)?.value
            ?: error("Publish an API catalog before adding an installation")
        val root = temporaryDirectory("xmake-own-installation-")
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        val programDirectory = File(root, "share/xmake").apply { mkdirs() }
        files.forEach { (path, text) ->
            val file = File(programDirectory, path).apply {
                parentFile.mkdirs()
                writeText(text)
            }
            assertNotNull("no VFS file under $path", LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file))
        }
        val installation = XMakeInstallLayoutFact(
            programDirectory = programDirectory.path,
            moduleDirectories = listOf("modules", "core/sandbox/modules/import").map { File(programDirectory, it).path },
        )
        source.publishApi(current.withInstallation(installation))
        return programDirectory
    }

    /** Copy the actual published snapshot, including changes made directly on the fake source. */
    private fun XMakeApiCatalog.withInstallation(installation: XMakeInstallLayoutFact): XMakeApiCatalog =
        XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                descriptionBuiltinApis = descriptionBuiltinApis,
                descriptionBuiltinModuleApis = descriptionBuiltinModuleApis,
                descriptionScopeApis = descriptionScopeApis,
                scriptBuiltinApis = scriptBuiltinApis,
                scriptBuiltinModuleApis = scriptBuiltinModuleApis,
                scriptExtensionModuleApis = scriptExtensionModuleApis,
                scriptCallableModuleApis = scriptCallableModuleApis,
                scriptInstanceApis = scriptInstanceApis,
                runtimeApiRegistrations = runtimeApiRegistrations,
                rootApiRegistrations = rootApiRegistrations,
                sourcesOk = sourcesOk,
                parameterSignatures = parameterSignatures,
                valueEnumerations = valueEnumerations,
                environment = environment.copy(installation = installation),
            ),
        )

    /** An installation with the modules `import("core")` reaches, where the one of xmake has
     *  them: `core` is a directory under `modules`, and `core.base.json` lies where `import`
     *  searches, exporting `encode`. */
    protected fun publishInstallationWithCoreModules(): File =
        publishInstallation(
            "modules/core/base/license.lua" to "",
            "core/sandbox/modules/import/core/base/json.lua" to "function sandbox_core_base_json.encode(luatable, opt) end",
        )

    protected fun clearApiCatalog() {
        catalogSource.clearApi()
    }

    /** Publishes the runtime fixture plus what the typed dump adds on a real
     *  xmake: the API types its interpreter registers for `scope.api` names, the
     *  value enumerations it owns and the values its API checkers accept. The
     *  checked-in fixture predates all three. */
    protected fun publishRuntimeApiTypes(
        vararg registrations: Pair<String, String>,
        xmakeVersion: String? = DocumentedSignatures.baselineVersion,
        platforms: List<String> = emptyList(),
        archs: List<String> = emptyList(),
        modes: List<String> = emptyList(),
        toolchains: List<String> = emptyList(),
        tools: List<String> = emptyList(),
        runtimes: List<String> = emptyList(),
        builtinRules: List<String> = emptyList(),
        valueChecks: List<XMakeApiValueCheck> = emptyList(),
        projectScopeKinds: List<String> = emptyList(),
        projectDescriptionLoaded: Boolean? = true,
    ) {
        val fixture = Json.decodeFromString<XMakeApis>(File(testDataPath, XMAKE_APIS_FIXTURE_NAME).readText())
        publishXMakeApis(
            fixture.copy(
                xmakeVersion = xmakeVersion,
                runtimeApiRegistrations = fixture.runtimeApiRegistrations + registrations.map { (name, apiType) ->
                    XMakeRuntimeApiRegistration(name, "interpreter.api_definitions", apiType)
                },
                platforms = platforms,
                archs = archs,
                modes = modes,
                toolchains = toolchains,
                tools = tools,
                runtimes = runtimes,
                builtinRules = builtinRules,
                apiValueChecks = valueChecks,
                projectScopeKinds = projectScopeKinds,
                projectDescriptionLoaded = projectDescriptionLoaded,
            ),
        )
    }

    private fun installCatalogFixtures(apis: XMakeApis, policies: XMakePolicies) {
        val source = FakeXMakeCatalogSource()
        source.publishApi(apis.toTestCatalog())
        val definitions = policies.map { policy ->
            XMakePolicyDefinition(
                name = XMakePolicyName(policy.name),
                description = policy.description,
                valueSchema = XMakePolicyValueSchema.Unknown,
            )
        }
        source.publishPolicy(XMakePolicyCatalog.from(XMakeRuntimePolicyFacts(definitions)))
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            source,
            testRootDisposable,
        )
    }

    protected fun configureXMakeLua(code: String): XMakeFile {
        myFixture.configureByText("xmake.lua", code)
        return myFixture.file as XMakeFile
    }

    protected val caret: String = "<caret>"

    protected fun code(source: IdeCodeBuilder.() -> String): IdeCodeScenario {
        val builder = IdeCodeBuilder()
        return builder.scenario(
            source = builder.source(),
            fixture = myFixture,
            declaration = ::findIdentifier,
            elementAtCaret = ::elementAtCaret,
        )
    }

    protected fun identifierAtCaret(code: String): LuaIdentifier {
        configureXMakeLua(code)
        return identifierAtCaret()
    }

    protected fun identifierAtCaret(): LuaIdentifier {
        val leaf = elementAtCaret()
        return requireNotNull(
            PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
                ?: leaf as? LuaIdentifier
        )
    }

    protected fun elementAtCaret(file: PsiFile = myFixture.file): PsiElement {
        val caretOffset = myFixture.caretOffset
        return file.findElementAt(caretOffset)
            ?: file.findElementAt((caretOffset - 1).coerceAtLeast(0))
            ?: error("No PSI element at caret")
    }

    private fun findIdentifier(name: String): LuaIdentifier =
        requireNotNull(
            PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
                .firstOrNull { it.name == name || it.text == name }
        ) {
            "Expected identifier '$name' in test file"
        }
}
