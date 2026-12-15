plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.20"
    application
}

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(kotlin("stdlib"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    testImplementation("junit:junit:4.13.2")
}

application {
    mainClass = "io.xmake.tools.snapshot.MainKt"
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.layout.projectDirectory.asFile
}

// `gradlew test --tests <a test of the plugin>` at the root reaches this task too,
// where nothing matches; the tool's own tests are run by this task's path.
tasks.test {
    filter.isFailOnNoMatchingTests = false
}
