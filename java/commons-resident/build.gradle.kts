// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A program that stays running for one user: its single instance, its local connection, its installed copies and its start at sign-in."

// A light client that starts once per call loads this module: it takes the JDK and JNA alone (no logging library, no framework), and what every call runs has no lambda and no
// method reference.
dependencies {
    // TimeBudget and HeapAdmission are in the signatures; PathProtection and the lock of a file too.
    api(project(":commons-base"))
    api(project(":commons-files"))
    implementation(project(":commons-process"))
    implementation(project(":commons-secure-files"))
    implementation(libs.jna)
    testImplementation(project(":commons-test"))
}

tasks.withType<Test>().configureEach {
    // JNA calls the system; a program that uses this module allows it the same way.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
