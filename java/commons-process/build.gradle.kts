// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Running operating system tools with deadlines and output limits, process trees, process identity, program lookup and account."

dependencies {
    implementation(project(":commons-base"))
    implementation(project(":commons-files"))
    testImplementation(project(":commons-test"))
    // ReleasedFolder waits with Spring's RetryTemplate.
    testImplementation("org.springframework:spring-core")
}
