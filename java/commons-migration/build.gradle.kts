// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "History-based migration of SQL scripts, translated to the dialect of the connected database product."

dependencies {
    api(project(":commons-database"))
    api(project(":commons-base"))
    implementation("org.slf4j:slf4j-api")
    testImplementation("com.h2database:h2")
    testImplementation("org.mockito:mockito-core")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
    testImplementation(project(":commons-test-database"))
}
