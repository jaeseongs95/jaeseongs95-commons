// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit: child JVMs, file system features, links, access denials, Git repositories, TLS stand-ins and real test databases."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-files"))
    api(project(":commons-crypto"))
    api(project(":commons-database"))
    api(project(":commons-migration"))
    api("org.junit.jupiter:junit-jupiter-api")
    implementation("org.junit.platform:junit-platform-launcher")
    implementation("com.zaxxer:HikariCP")
}
