// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Sealing of stored secrets (AES-GCM with a key file), a private secret storage, key files, segment encryption, Ed25519 signatures and signed jar checks."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-files"))
    implementation("org.slf4j:slf4j-api")
    testImplementation(project(":commons-test"))
    // the identity of a file on a host, which a storage is given
    testImplementation(project(":commons-secure-files"))
    testImplementation(libs.jimfs)
    testImplementation(libs.guava) { because("CVE-2026-102554: jimfs 1.3.2 asks for 33.7.1-jre") }
}

tasks.withType<Test>().configureEach {
    // the identity of a file is asked of the system through JNA
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
