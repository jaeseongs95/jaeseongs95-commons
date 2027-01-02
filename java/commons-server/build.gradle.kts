// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Server security and transport building blocks: attempt limits, stateless challenges, Ed25519 signature verification, JWT decoding, security headers, body limits, signed jar checks and loopback binding."

dependencies {
    api(project(":commons-base"))
    implementation(project(":commons-crypto"))
    implementation(project(":commons-http"))
    api("org.springframework.security:spring-security-web")
    api("org.springframework.security:spring-security-oauth2-jose")
    // The filter and the client types that are part of the API.
    api("org.springframework:spring-web")
    api("org.springframework.boot:spring-boot")
    api("org.springframework.boot:spring-boot-http-client")
    // ManagementPortType, which tells whether the actuator opens a listener of its own.
    implementation("org.springframework.boot:spring-boot-actuator-autoconfigure")
    api("jakarta.validation:jakarta.validation-api")
    implementation("org.slf4j:slf4j-api")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
    testImplementation("org.springframework:spring-test")
    testImplementation(project(":commons-test"))
}
