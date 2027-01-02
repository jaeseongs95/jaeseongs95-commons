// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A Streamable HTTP transport for MCP servers, tool schemas, and the parts an MCP client needs."

dependencies {
    implementation(project(":commons-base"))
    implementation(project(":commons-json"))
    testImplementation(project(":commons-test"))
}
