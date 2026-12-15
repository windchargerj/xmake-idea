import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

val pluginVersion = providers.gradleProperty("pluginVersion")
val pluginSinceBuild = providers.gradleProperty("pluginSinceBuild")
val runIdeVersion = providers.gradleProperty("runIdeVersion")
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
            types = listOf(
                IntelliJPlatformType.CLion,
                IntelliJPlatformType.IntellijIdea
            )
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
    generateGrammarSource {
        outputDirectory = outputDirectory.resolve("io/xmake/lang/lua/grammar")
        arguments = listOf(
            "-package", "io.xmake.lang.lua.grammar",
            "-long-messages",
        )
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
