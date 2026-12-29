// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

// The root project is no module: it only adds up the coverage of all of them (./gradlew testCodeCoverageReport), so that code a module's tests do not reach but another module's tests do
// is counted. https://docs.gradle.org/current/userguide/jacoco_report_aggregation_plugin.html
plugins {
    base
    `jacoco-report-aggregation`
}

jacoco {
    toolVersion = libs.versions.jacoco.get()
}

dependencies {
    // Only the paths of the other projects are read, which Isolated Projects allows.
    subprojects.filter { it.name != "commons-e2e" }.forEach { jacocoAggregation(project(it.path)) }
}

reporting {
    reports {
        register<JacocoCoverageReport>("testCodeCoverageReport") {
            testSuiteName = "test"
        }
    }
}
