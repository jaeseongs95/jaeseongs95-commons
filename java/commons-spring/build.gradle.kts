// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Spring support: UTC timestamp converters, insert-only repository fragments, guarded writes, catalog message sources and validation constraints."

dependencies {
    api(project(":commons-database"))
    implementation(project(":commons-base"))
    api("org.springframework.boot:spring-boot-autoconfigure")
    api("org.springframework.data:spring-data-jdbc")
    api("jakarta.validation:jakarta.validation-api")
    api("org.springframework:spring-aop")
    implementation("org.aspectj:aspectjweaver")
    implementation("org.springframework:spring-webmvc")
    api("tools.jackson.core:jackson-databind")
    implementation("org.slf4j:slf4j-api")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    // Only the order of UtcTimestampConversions names it; as a run time dependency it would bring its auto-configuration into every consumer.
    compileOnly("org.springframework.boot:spring-boot-data-jdbc")
    testImplementation(project(":commons-test"))
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.springframework.boot:spring-boot-data-jdbc")
    testImplementation("com.h2database:h2")
    testRuntimeOnly("org.yaml:snakeyaml")
}
