// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

// The root project is no module: it only adds up the coverage of all of them (./gradlew testCodeCoverageReport), so that code a module's tests do not reach but another module's tests do
// is counted. Gradle's jacoco-report-aggregation plugin takes the data of one test suite only, and the data here is also that of databaseTest and of the builds the tests start, so each
// module offers its execution data, classes and sources (CommonsLibraryPlugin) and this report takes all of them:
// https://docs.gradle.org/current/userguide/how_to_share_outputs_between_projects.html
plugins {
    base
    jacoco
}

repositories {
    mavenCentral()
}

jacoco {
    toolVersion = libs.versions.jacoco.get()
}

// Only the paths of the other projects are read, which Isolated Projects allows.
val modulePaths = subprojects.map { it.path }.filter { it != ":commons-e2e" }

val coverageModules = configurations.register("coverageModules") {
    isCanBeResolved = false
    isCanBeConsumed = false
}
dependencies {
    modulePaths.forEach { add(coverageModules.name, project(it)) }
}

val coverageKind = Attribute.of("io.github.jaeseongs95.commons.coverage", String::class.java)

fun coverage(name: String, kind: String): Provider<FileCollection> = configurations.register(name) {
    isCanBeResolved = true
    isCanBeConsumed = false
    extendsFrom(coverageModules.get())
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named("commons-coverage"))
        attribute(coverageKind, kind)
    }
}.map { it.incoming.files }

val coverageData = coverage("coverageData", "commons-coverage-data")
val coverageClasses = coverage("coverageClasses", "commons-coverage-classes")
val coverageSources = coverage("coverageSources", "commons-coverage-sources")

tasks.register<JacocoReport>("testCodeCoverageReport") {
    group = "verification"
    description = "Reports the line and branch coverage of all modules from every execution data file of every module."
    // databaseTest is not run for a report; when it ran, its data counts too.
    mustRunAfter(modulePaths.map { "$it:databaseTest" })
    executionData.from(coverageData.map { folders -> folders.asFileTree.matching { include("*.exec") } })
    classDirectories.from(coverageClasses)
    sourceDirectories.from(coverageSources)
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}
