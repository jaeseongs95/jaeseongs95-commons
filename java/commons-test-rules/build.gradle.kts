// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Rules of sources, syntax trees and class dependencies that a build checks with tests."

dependencies {
    api(libs.archunit)
    testImplementation(project(":commons-test"))
}
