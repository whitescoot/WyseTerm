import org.gradle.api.tasks.SourceSetContainer
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Explicit targets (instead of a toolchain) so any installed JDK 17+ works, e.g. the one bundled with Android Studio.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<KotlinCompile>().configureEach {
    kotlinOptions.jvmTarget = "17"
}

// Dependency-free tests (no JUnit): ./gradlew :core:selfTest
tasks.register<JavaExec>("selfTest") {
    val sourceSets = project.extensions.getByType<SourceSetContainer>()
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.wyseterm.core.SelfTestKt")
}
