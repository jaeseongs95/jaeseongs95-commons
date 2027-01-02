// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit: waiting, child JVMs and processes, file system features and faults, links, access, Git repositories, HTTP and TLS stand-ins, clocks, logs and signing fixtures."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-files"))
    api(project(":commons-crypto"))
    implementation(project(":commons-process"))
    // ForeignAccess names the group of everyone by its security identifier.
    implementation(project(":commons-secure-files"))
    api("org.junit.jupiter:junit-jupiter-api")
    // LogCapture reads the log through Logback; only a test that uses it needs Logback, which it brings itself.
    compileOnly("ch.qos.logback:logback-classic")
    testImplementation("ch.qos.logback:logback-classic")
}

tasks.withType<Test>().configureEach {
    // The names of well-known accounts are asked of the system through JNA.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
