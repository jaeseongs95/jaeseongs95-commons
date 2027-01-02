// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit on a real database: one pool per test JVM, a migrated schema per test class and overlapping transactions."

dependencies {
    api(project(":commons-test"))
    api(project(":commons-crypto"))
    api(project(":commons-database"))
    api(project(":commons-migration"))
    api("org.junit.jupiter:junit-jupiter-api")
    implementation("com.zaxxer:HikariCP")
}
