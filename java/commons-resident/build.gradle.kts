// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A program that stays running for one user: its single instance, its local connection, its installed copies and its start at sign-in."

// A light client that starts once per call loads this module: it takes the JDK and JNA alone (no logging library, no framework), and what every call runs has no lambda and no
// method reference.
dependencies {
    // TimeBudget, HeapAdmission, PathProtection, the lock of a file and ToolRunner are in the signatures.
    api(project(":commons-base"))
    api(project(":commons-files"))
    api(project(":commons-process"))
    implementation(project(":commons-secure-files"))
    implementation(libs.jna)
    testImplementation(project(":commons-test"))
}

tasks.withType<Test>().configureEach {
    // JNA calls the system, also for the pinned folders of secure-files; a program that uses this module allows it the same way.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
