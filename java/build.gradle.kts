// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

// The root project is no module: it only adds up the coverage of all of them (./gradlew jacocoAggregateReport), so that code a module's tests do not reach but another module's tests do
// is counted. The report is the coverage-aggregate plugin of commons-gradle; gradle.properties says which project is left out.
plugins {
    base
    id("io.github.jaeseongs95.commons.coverage-aggregate")
}

repositories {
    mavenCentral()
}

jacoco {
    toolVersion = libs.versions.jacoco.get()
}

tasks.named("check") {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}
