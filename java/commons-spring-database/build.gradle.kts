// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Spring Data JDBC support: UTC timestamp converters, insert-only repository fragments, guarded writes and column type settings."

dependencies {
    api(project(":commons-spring"))
    api(project(":commons-database"))
    api(project(":commons-base"))
    api("org.springframework.boot:spring-boot-autoconfigure")
    api("org.springframework.data:spring-data-jdbc")
    api("jakarta.validation:jakarta.validation-api")
    api("org.springframework:spring-aop")
    implementation("org.slf4j:slf4j-api")
    // Only the order of UtcTimestampConversions names it; as a run time dependency it would bring its auto-configuration into every consumer.
    compileOnly("org.springframework.boot:spring-boot-data-jdbc")
    testImplementation(project(":commons-test"))
    testImplementation(project(":commons-test-database"))
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.springframework.boot:spring-boot-data-jdbc")
    testImplementation("com.h2database:h2")
    testRuntimeOnly("org.yaml:snakeyaml")
}
