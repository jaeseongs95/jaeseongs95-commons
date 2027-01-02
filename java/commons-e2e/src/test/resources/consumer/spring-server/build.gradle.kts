// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    application
}

val commonsVersion = providers.gradleProperty("commonsVersion").get()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:${providers.gradleProperty("springBootVersion").get()}"))
    implementation("io.github.jaeseongs95.commons:commons-crypto:$commonsVersion")
    implementation("io.github.jaeseongs95.commons:commons-spring:$commonsVersion")
    implementation("io.github.jaeseongs95.commons:commons-spring-database:$commonsVersion")
    implementation("io.github.jaeseongs95.commons:commons-server:$commonsVersion")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // commons-spring-database brings Spring's JDBC support, so the application has a data source, as its consumers do.
    runtimeOnly("com.h2database:h2")
}

application {
    mainClass = "e2e.Main"
}
