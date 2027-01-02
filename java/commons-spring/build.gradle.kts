// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Spring support: catalog message sources, the locale of a request, the source of randomness and validation constraints."

dependencies {
    implementation(project(":commons-database"))
    implementation(project(":commons-base"))
    api("org.springframework:spring-context")
    api("jakarta.validation:jakarta.validation-api")
    implementation("org.aspectj:aspectjweaver")
    compileOnly("org.springframework:spring-webmvc")
    api("tools.jackson.core:jackson-databind")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("org.yaml:snakeyaml")
    testImplementation(project(":commons-test"))
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework.boot:spring-boot-test")
}
