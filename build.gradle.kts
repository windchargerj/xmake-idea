import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel
import java.nio.file.Files

val pluginVersion = providers.gradleProperty("pluginVersion")
val pluginSinceBuild = providers.gradleProperty("pluginSinceBuild")
val runIdeVersion = providers.gradleProperty("runIdeVersion")
val verifierIde = providers.gradleProperty("verifierIde").orNull
val verifierArchive = providers.gradleProperty("verifierArchive")
val localChangeNotes = providers.fileContents(layout.projectDirectory.file("change-notes.html")).asText
val localDescription = providers.fileContents(layout.projectDirectory.file("description.html")).asText

plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.kotlin.jvm") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.20"
    id("org.jetbrains.changelog") version "2.5.0"
    antlr
}

group = "io.xmake"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

kotlin {
    jvmToolchain(25)
}

intellijPlatform {
    pluginConfiguration {
        version = pluginVersion
        changeNotes = localChangeNotes
        description = localDescription
        ideaVersion {
            sinceBuild = pluginSinceBuild
        }
    }

    pluginVerification.ides {
        select {
            types = when (verifierIde) {
                null -> listOf(IntelliJPlatformType.CLion, IntelliJPlatformType.IntellijIdea)
                "CL" -> listOf(IntelliJPlatformType.CLion)
                "IU" -> listOf(IntelliJPlatformType.IntellijIdea)
                else -> error("Expected -PverifierIde=CL or IU, got $verifierIde")
            }
            sinceBuild = pluginSinceBuild
        }
    }
}

dependencies {
    antlr("org.antlr:antlr4:4.13.2")
    implementation("org.antlr:antlr4-runtime:4.13.2")
    intellijPlatform {
        clion(runIdeVersion)
        bundledModule("intellij.platform.buildView")
        bundledModule("intellij.platform.debugger")
        bundledModule("intellij.platform.externalSystem")
        bundledPlugin("intellij.ssh.plugin")
        testFramework(TestFrameworkType.Platform)
        pluginModule(project(":clion"))
    }
    testImplementation("junit:junit:4.13.2")
}

sourceSets {
    main {
        antlr.setSrcDirs(listOf("src/main/antlr/io/xmake/lang/lua/grammar"))
    }
}

val disabledTestPlugins = listOf(
    "org.jetbrains.plugins.vue",
    "org.jetbrains.plugins.clion.radler",
    "com.intellij.clion.stm32",
    // SARIF Viewer fails at startup because the test project's temp:///src has no NIO path.
    "intellij.sarif.viewer",
)

fun Test.useRootTests() {
    useJUnit()
    include("io/xmake/**/**")
}

tasks {
    verifyPlugin {
        verifierIde?.let { ide ->
            verificationReportsDirectory.set(layout.buildDirectory.dir("reports/pluginVerifier-$ide"))
        }
        // Allocate at execution time so configuration cache hits also get a fresh verifier home.
        doFirst {
            val home = Files.createTempDirectory(temporaryDir.toPath(), "home-")
            (this as JavaExec).systemProperty("plugin.verifier.home.dir", home.toString())
        }
        failureLevel.set(failureLevel.get() + FailureLevel.INVALID_PLUGIN + FailureLevel.MISSING_DEPENDENCIES)

        // CI verifies the archive from the build job. Local runs still depend on buildPlugin.
        verifierArchive.orNull?.let { path ->
            val archive = layout.projectDirectory.file(path)
            require(archive.asFile.isFile) { "Plugin archive not found (-PverifierArchive): ${archive.asFile}" }
            archiveFile.set(archive)
        }
    }

    generateGrammarSource {
        packageName.set("io.xmake.lang.lua.grammar")
        arguments = listOf("-long-messages")
    }

    compileKotlin {
        dependsOn(generateGrammarSource)
    }

    compileTestKotlin {
        dependsOn(generateTestGrammarSource)
    }

    prepareTestSandbox {
        disabledPlugins.addAll(disabledTestPlugins)
    }

    test {
        useRootTests()
    }
}

fun Test.isolateTestProcess(sandbox: File) {
    val home = sandbox.resolve("home")
    val tmp = sandbox.resolve("tmp")
    val directories = mapOf(
        "HOME" to home, "USERPROFILE" to home,
        "XMAKE_GLOBALDIR" to home, "XMAKE_CONFIGDIR" to home,
        "APPDATA" to home.resolve("roaming"), "LOCALAPPDATA" to home.resolve("local"),
        "XDG_CACHE_HOME" to home.resolve(".cache"),
        "XDG_CONFIG_HOME" to home.resolve(".config"),
        "XDG_DATA_HOME" to home.resolve(".local/share"),
        "TEMP" to tmp, "TMP" to tmp, "TMPDIR" to tmp,
    )
    systemProperty("user.home", home.path)
    systemProperty("java.io.tmpdir", tmp.path)
    environment(directories.mapValues { it.value.path })
    doFirst {
        directories.values.toSet().forEach { Files.createDirectories(it.toPath()) }
    }
}

// Each Test task gets one IDE and its own writable sandbox.
val parallelTestResults = List(2) { index ->
    val name = "parallelTest${index + 1}"
    val sandbox = layout.buildDirectory.dir("idea-sandbox/$name")
    val ide = intellijPlatformTesting.testIde.create(name)
    ide.sandboxDirectory.set(sandbox)
    ide.plugins {
        // Probing Python in a fresh shard home can trigger a Windows runtime download.
        disablePlugins(disabledTestPlugins + "PythonCore")
    }
    ide.prepareSandboxTask {
        testSandbox.set(true)
        sandboxSuffix.set("")
    }
    ide.task {
        useRootTests()
        isolateTestProcess(sandbox.get().asFile)
        maxParallelForks = 1

        // Share the root test framework while keeping testIde's own sandbox JARs and instrumentation.
        val rootTest = tasks.prepareTest.get()
        intellijPlatformTestClasspathConfiguration.from(rootTest.intellijPlatformTestClasspathConfiguration)
        val testOutput = sourceSets.test.get().output
        testClassesDirs = testClassesDirs + testOutput.classesDirs
        classpath = classpath + testOutput

        exclude { entry ->
            val path = entry.relativePath.pathString
            if (entry.isDirectory || !path.endsWith(".class")) return@exclude false
            val outerClass = path.removeSuffix(".class").substringBefore('$').replace('/', '.')
            Math.floorMod(outerClass.hashCode(), 2) != index
        }
    }
    ide.task.flatMap { it.binaryResultsDirectory }
}

tasks.register<TestReport>("parallelTest") {
    group = "verification"
    description = "Runs the root project's tests in two independent IDE sandboxes."
    testResults.from(parallelTestResults)
    destinationDirectory.set(layout.buildDirectory.dir("reports/tests/parallelTest"))
}
