// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A frame for command line programs: commands, options, messages and exit codes."

dependencies {
    implementation(project(":commons-base"))
    testImplementation(project(":commons-test"))
}
