package io.xmake.lang

import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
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
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.lang.xmake.language.ProjectLuaDialect
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.project.language.XMakeApiValueCheck
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeRuntimeApiRegistration
import java.io.File
import java.nio.file.Files

abstract class XMakeTestCase : BasePlatformTestCase() {

    private var previousAutoPopup: Boolean? = null
    private var previousDialect: ProjectLuaDialect.State? = null

    override fun getTestDataPath(): String = XMakeTestData.directoryPath

    override fun getBasePath(): String = "testData"

    override fun setUp() {
        // CLion Radler can enable documentation popups during the first fixture startup.
        previousAutoPopup = ApplicationManager.getApplication()
            ?.serviceIfCreated<CodeInsightSettings>()?.AUTO_POPUP_JAVADOC_INFO
        super.setUp()
        previousDialect = project.serviceIfCreated<ProjectLuaDialect>()?.state?.copy()
        CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO = false
        loadXMakeApis()
    }

    override fun tearDown() {
        try {
            previousAutoPopup?.let { CodeInsightSettings.getInstance().AUTO_POPUP_JAVADOC_INFO = it }
            // The light project can outlive the test. Don't start its dialect service just to reset it.
            project.serviceIfCreated<ProjectLuaDialect>()?.let { dialect ->
                val original = previousDialect ?: ProjectLuaDialect.State()
                if (dialect.state != original) dialect.loadState(original)
            }
        } finally {
            super.tearDown()
        }
    }

    protected fun loadXMakeApis() {
        // A configured project owns its description and never searches the developer's Xmake.
        val root = requireNotNull(myFixture.findFileInTempDir(""))
        val source = FakeXMakeCatalogSource(localProjectDirectory = root.path)
        source.publishApi(defaultApiCatalog)
        source.publishPolicy(defaultPolicyCatalog)
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            source,
            testRootDisposable,
        )
    }

    protected fun recordedApis(transform: (XMakeApis) -> XMakeApis = { it }): XMakeApis = transform(editorApis())

    private val catalogSource: FakeXMakeCatalogSource
        get() = project.service<XMakeCatalogSource>() as? FakeXMakeCatalogSource
            ?: error("XMakeTestCase API fixture requires FakeXMakeCatalogSource")

    protected fun publishXMakeApis(apis: XMakeApis) {
        catalogSource.publishApi(apis.toTestCatalog())
    }

    /** Registers cleanup with the fixture, including when a test fails. */
    protected fun temporaryDirectory(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { directory ->
            Disposer.register(testRootDisposable) {
                check(FileUtil.delete(directory)) { "Could not delete test directory $directory" }
            }
        }

    /** Installs [files] relative to a temporary Xmake program directory and publishes its import paths. */
    protected fun publishInstallation(vararg files: Pair<String, String>): File {
        val source = catalogSource
        val current = (source.apiCatalog() as? CatalogSnapshot.Ready)?.value
            ?: error("Publish an API catalog before adding an installation")
        val root = temporaryDirectory("xmake-own-installation-")
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        val programDirectory = Files.createDirectories(root.toPath().resolve("share/xmake")).toFile()
        files.forEach { (path, text) ->
            val file = File(programDirectory, path).apply {
                parentFile.mkdirs()
                writeText(text)
            }
            assertNotNull("no VFS file under $path", LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file))
        }
        source.publishApi(current.withInstallation(programDirectory))
        return programDirectory
    }

    /** Xmake exposes the core directory and the sandbox's JSON module through different roots. */
    protected fun publishInstallationWithCoreModules(): File =
        publishInstallation(
            "modules/core/base/license.lua" to "",
            "core/sandbox/modules/import/core/base/json.lua" to "function sandbox_core_base_json.encode(luatable, opt) end",
        )

    protected fun clearApiCatalog() {
        catalogSource.clearApi()
    }

    /** Add interpreter registrations, value checks and project facts absent from the recorded dump. */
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
        publishXMakeApis(
            runtimeExport.copy(
                xmakeVersion = xmakeVersion,
                runtimeApiRegistrations = runtimeExport.runtimeApiRegistrations + registrations.map { (name, apiType) ->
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
}

// Only catalog conversion reads this export. recordedApis gives test callbacks a fresh decode.
private val runtimeExport by lazy { editorApis() }
private val defaultApiCatalog by lazy { runtimeExport.toTestCatalog() }
