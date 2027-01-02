// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Files and folders that other accounts of the machine must not reach: pinned folders, access control lists and private temporary files."

dependencies {
    api(project(":commons-files"))
    // WindowsOwnership takes a ToolRunner in its signature.
    api(project(":commons-process"))
    implementation(project(":commons-base"))
    implementation(libs.jna)
    testImplementation(project(":commons-test"))
    testImplementation(project(":commons-test-rules"))
    testImplementation(libs.jimfs)
    testImplementation(libs.guava) { because("CVE-2026-102554: jimfs 1.3.2 asks for 33.7.1-jre") }
}

tasks.withType<Test>().configureEach {
    // JNA calls the system; a program that uses this module allows it the same way.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
