// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "An append-only store of encrypted files written in segments."

dependencies {
    api(project(":commons-crypto"))
    implementation(project(":commons-base"))
    implementation(project(":commons-files"))
    implementation(project(":commons-secure-files"))
    testImplementation(project(":commons-test"))
}
