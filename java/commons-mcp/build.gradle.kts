// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A Streamable HTTP transport for MCP servers, tool schemas, and the parts an MCP client needs."

dependencies {
    api(libs.mcp.core)
    // The types of commons-base and of Jackson are part of the signatures.
    api(project(":commons-base"))
    api(project(":commons-json"))
    implementation(libs.mcp.json.jackson3)
    implementation("org.slf4j:slf4j-api")
    // The server parts need Spring Web MVC; a program that only calls a server does not get a web stack.
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("org.springframework.boot:spring-boot-web-server")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    testImplementation("org.springframework:spring-webmvc")
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework.boot:spring-boot-web-server")
    testImplementation("org.springframework.boot:spring-boot-starter-tomcat")
    testImplementation("org.mockito:mockito-core")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
}
