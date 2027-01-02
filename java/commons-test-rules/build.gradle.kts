// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Rules of sources, syntax trees and class dependencies that a build checks with tests."

dependencies {
    api(libs.archunit)
    testImplementation(project(":commons-test"))
    // The rules name the types of Spring and Jackson as texts only; their tests need the classes that the samples use.
    testImplementation("org.springframework:spring-context")
    testImplementation("org.springframework:spring-jdbc")
    testImplementation("org.springframework:spring-tx")
    testImplementation("tools.jackson.core:jackson-databind")
    // Samples of the rules of the web layer: a controller advice and a servlet filter.
    testImplementation("org.springframework:spring-webmvc")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
}
