// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

pluginManagement {
    // The convention plugins of this build live in an included build, not buildSrc:
    // https://docs.gradle.org/current/userguide/sharing_build_logic_between_subprojects.html
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
    }
}

plugins {
    // A machine without JDK 25 gets one downloaded for the toolchain; a machine that has one never downloads.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("io.github.jaeseongs95.commons.veridger-settings")
}

rootProject.name = "jaeseongs95-commons"

// Each shared module is one folder named commons-<area>. Add a module here and nowhere else.
include(
    "commons-base", "commons-files", "commons-crypto", "commons-process", "commons-json",
    "commons-database", "commons-migration", "commons-spring", "commons-server", "commons-test", "commons-gradle",
    "commons-secure-files", "commons-http", "commons-spring-database", "commons-test-database", "commons-test-browser", "commons-test-rules",
    "commons-test-report", "commons-segment-store", "commons-oauth", "commons-mcp", "commons-cli", "commons-resident", "commons-java-source", "commons-test-spring", "commons-install",
)

// Not published and no module: the builds that consume the published artifacts from a repository.
include("commons-e2e")
