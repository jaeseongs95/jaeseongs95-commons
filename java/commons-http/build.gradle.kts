// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "HTTP client building blocks: response deadlines, bounded downloads and connections to checked addresses only."

dependencies {
    api(project(":commons-base"))
    // Only a consumer that uses the classes built on it puts it on the class path.
    compileOnly("org.apache.httpcomponents.client5:httpclient5")
    testImplementation("org.apache.httpcomponents.client5:httpclient5")
    testImplementation(project(":commons-test"))
}
