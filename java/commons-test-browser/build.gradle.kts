// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit that drives a web browser."

dependencies {
    api(project(":commons-test"))
    api("org.junit.jupiter:junit-jupiter-api")
    // The values of a script and the events of the protocol are JSON nodes, which the API hands out.
    api("tools.jackson.core:jackson-databind")
    implementation(project(":commons-process"))
    implementation(project(":commons-files"))
}
