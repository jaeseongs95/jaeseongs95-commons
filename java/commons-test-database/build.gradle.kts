// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit on a real database: a database of its own for each test, and overlapping transactions."

dependencies {
    api(project(":commons-test"))
    api(project(":commons-crypto"))
    api(project(":commons-database"))
    api(project(":commons-migration"))
    api("org.junit.jupiter:junit-jupiter-api")
    api("com.zaxxer:HikariCP")
    implementation("org.slf4j:slf4j-api")
    testImplementation("ch.qos.logback:logback-classic")
    // the leases of a memory database are tested without a server
    testImplementation("com.h2database:h2")
}
