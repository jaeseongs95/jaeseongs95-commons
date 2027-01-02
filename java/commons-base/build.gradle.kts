// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Secret values, digests, timestamps, frozen values and safe failure summaries shared by every other module."

dependencies {
    // The annotations on SecretValue are read only by an application that has Jackson, which brings them at run time.
    compileOnlyApi("com.fasterxml.jackson.core:jackson-annotations")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
}
