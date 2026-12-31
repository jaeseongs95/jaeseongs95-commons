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
    implementation("io.github.jaeseongs95.commons:commons-database:$commonsVersion")
    implementation("io.github.jaeseongs95.commons:commons-migration:$commonsVersion")
    implementation("org.springframework:spring-jdbc")
    runtimeOnly("com.h2database:h2")
}

application {
    mainClass = "e2e.Main"
}
