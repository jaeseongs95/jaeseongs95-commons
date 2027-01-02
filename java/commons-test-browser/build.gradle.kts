// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test support for JUnit that drives a web browser."

dependencies {
    api(project(":commons-test"))
    api("org.junit.jupiter:junit-jupiter-api")
    implementation(project(":commons-process"))
    implementation(project(":commons-files"))
    implementation("tools.jackson.core:jackson-databind")
}
