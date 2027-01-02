// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "HTTP client building blocks: response and idle deadlines, bounded downloads, the latest release of a GitHub repository, connections to checked addresses only and the connections of a caller."

dependencies {
    api(project(":commons-base"))
    // Only a consumer that uses the classes built on it puts it on the class path.
    compileOnly("org.apache.httpcomponents.client5:httpclient5")
    compileOnly("tools.jackson.core:jackson-databind")
    testImplementation("org.apache.httpcomponents.client5:httpclient5")
    testImplementation("tools.jackson.core:jackson-databind")
    testImplementation(project(":commons-test"))
}
