// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    // Not the library conventions: this project is not published. It consumes what the modules publish.
    java
    id("io.github.jaeseongs95.commons.veridger-test-repository")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(platform(libs.jackson.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testImplementation(gradleTestKit())
    // Veridger JUnit 5 test adapter (test-only); the builds under test take commons-test from the repository.
    testImplementation(libs.veridger.test.adapter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

// Every module of the settings but this one is published. Only the paths of the other projects are read: no other project's model is touched.
val modulePaths = rootProject.subprojects.map { it.path }.filter { it != project.path }
val publishTasks = modulePaths.map { "$it:publishAllPublicationsToE2eRepository" }
val e2eRepository = layout.settingsDirectory.dir("build/e2e-repository")

tasks.test {
    useJUnitPlatform()
    dependsOn(publishTasks)
    // The consumer builds do not inherit the tokens of the pipeline, as the tests of the modules do not.
    io.github.jaeseongs95.commons.gradle.WithheldEnvironment.remove(project, this)
    systemProperty("commons.e2e.repository", e2eRepository.asFile.toURI().toString())
    systemProperty("commons.e2e.version", project.version.toString())
    systemProperty("commons.e2e.modules", modulePaths.joinToString(",") { it.removePrefix(":") })
    systemProperty("commons.e2e.springBootVersion", libs.versions.springBoot.get())
    // The builds under test download from repositories and start processes, and what was published is not an input Gradle tracks here.
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("the test runs real builds against the published artifacts") { true }
}
