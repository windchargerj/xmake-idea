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
        disabledPlugins.add("org.jetbrains.plugins.vue")
        disabledPlugins.add("org.jetbrains.plugins.clion.radler")
        disabledPlugins.add("com.intellij.clion.stm32")
    }

    test {
        useJUnit()
        include("io/xmake/**/**")
    }
}
