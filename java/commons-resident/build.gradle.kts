// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A program that stays running for one user: its single instance, its local connection, its installed copies and its start at sign-in."

dependencies {
    implementation(project(":commons-base"))
    implementation(project(":commons-files"))
    // UserAutostart takes a ToolRunner in its signature.
    api(project(":commons-process"))
    implementation(project(":commons-secure-files"))
    testImplementation(project(":commons-test"))
}

tasks.withType<Test>().configureEach {
    // The pinned folders of secure-files call Windows through JNA.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
