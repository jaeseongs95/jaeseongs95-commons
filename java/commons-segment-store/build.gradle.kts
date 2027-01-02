// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "An append-only store of encrypted files written in segments."

dependencies {
    api(project(":commons-crypto"))
    api(project(":commons-secure-files"))
    implementation(project(":commons-files"))
    testImplementation(project(":commons-test"))
}

tasks.withType<Test>().configureEach {
    // a folder is pinned and a file identified through JNA
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
