// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Test tools for servlets and Spring applications: sessions, client addresses, routes, a MockMvc browser, Inertia pages, passkey ceremonies, cookie sessions and validation wiring."

dependencies {
    api(project(":commons-test"))
    // Each is needed by some of the tools alone; an application that tests with one of them has it already.
    compileOnly("org.springframework:spring-test")
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("org.springframework.security:spring-security-web")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("jakarta.validation:jakarta.validation-api")
    compileOnly("org.springframework.boot:spring-boot")
    compileOnly("org.springframework.boot:spring-boot-web-server")
    compileOnly("org.springframework.boot:spring-boot-tomcat")
    compileOnly("org.apache.tomcat.embed:tomcat-embed-core")
    compileOnly("tools.jackson.core:jackson-databind")
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework:spring-webmvc")
    testImplementation("org.springframework.security:spring-security-web")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
    testImplementation("jakarta.validation:jakarta.validation-api")
    testImplementation("org.springframework.boot:spring-boot")
    testImplementation("org.springframework.boot:spring-boot-web-server")
    testImplementation("org.springframework.boot:spring-boot-tomcat")
    testImplementation("org.apache.tomcat.embed:tomcat-embed-core")
    testImplementation("tools.jackson.core:jackson-databind")
    // The validator, its expression language and the repository marker that the validation check is tried against.
    testImplementation("org.hibernate.validator:hibernate-validator")
    testRuntimeOnly("org.apache.tomcat.embed:tomcat-embed-el")
    testImplementation("org.springframework.data:spring-data-commons")
}
