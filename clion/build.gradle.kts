plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.20"
    id("org.jetbrains.intellij.platform.module")
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    compileOnly(project(":"))

    intellijPlatform {
        clion(providers.gradleProperty("runIdeVersion"))
        bundledModule("intellij.platform.dap")
        bundledModule("intellij.clion.projectStatus")
        bundledModule("intellij.clion.toolchains")
        bundledModule("intellij.cidr.projectModel")
        bundledModule("intellij.cidr.workspaceModel")
        bundledPlugin("com.intellij.nativeDebug")
        bundledPlugin("com.intellij.clion-compdb")
    }
}

tasks.named("instrumentTestCode") {
    mustRunAfter(tasks.named("instrumentCode"))
}
