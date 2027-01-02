// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Installing a service on Windows and Linux: service definitions, managed files, backups, AOT training and health checks."

dependencies {
    implementation(project(":commons-base"))
    implementation(project(":commons-files"))
    implementation(project(":commons-process"))
    implementation(project(":commons-secure-files"))
    testImplementation(project(":commons-test"))
}
