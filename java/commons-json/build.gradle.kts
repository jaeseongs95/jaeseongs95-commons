// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Jackson 3 mappers: a shared mapper, a strict mapper, canonical JSON with its digest and immutable JSON values."

dependencies {
    api(project(":commons-base"))
    api("tools.jackson.core:jackson-databind")
    runtimeOnly("com.fasterxml.jackson.core:jackson-annotations")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
}
