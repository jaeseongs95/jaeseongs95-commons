// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit: child JVMs, file system features, links, access denials, Git repositories and TLS stand-ins."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-files"))
    api(project(":commons-crypto"))
    implementation(project(":commons-process"))
    api("org.junit.jupiter:junit-jupiter-api")
}
