// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Reading test reports: JUnit XML, coverage XML and the results they hold, with limits that the caller gives."

dependencies {
    implementation(project(":commons-base"))
    testImplementation(project(":commons-test"))
}
