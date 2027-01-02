// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "JDK-only types every module shares: secrets, digests, canonical JSON text, timestamps, versions, frozen values, text rules, addresses and safe failure summaries."

dependencies {
    // The annotations on SecretValue are read only by an application that has Jackson, which brings them at run time.
    compileOnlyApi("com.fasterxml.jackson.core:jackson-annotations")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
}
