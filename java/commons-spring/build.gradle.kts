// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Spring support: catalog message sources and nested message arguments, settings file loaders, warnings about deprecated settings, the support of a server of screens (Accept-Encoding, link and list addresses, page links, the kind of device, strict request bodies, refused field names, problem responses, error pages and Inertia pages of a Vite build), the command line options that name a secret, the operands of a command line, a typed password as a property, the locale of a request, the source of randomness, an environment with the settings of one call alone, validation constraints and an object made once per bean factory."

dependencies {
    // The types of commons-base are in the signatures of the deprecation warnings and of the nested arguments.
    api(project(":commons-base"))
    api("org.springframework:spring-context")
    api("org.springframework.boot:spring-boot")
    api("jakarta.validation:jakarta.validation-api")
    api("tools.jackson.core:jackson-databind")
    implementation("org.slf4j:slf4j-api")
    // Each is needed by the web package or the YAML loader alone, so an application that uses that part has it already.
    compileOnly("org.springframework:spring-web")
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("org.yaml:snakeyaml")
    testImplementation(project(":commons-test"))
    testImplementation("org.springframework:spring-test")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.springframework:spring-webmvc")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
    testImplementation("org.yaml:snakeyaml")
    // The reporter of an unreadable settings file configures the logging of the application, and a test captures the log.
    testImplementation("ch.qos.logback:logback-classic")
}
