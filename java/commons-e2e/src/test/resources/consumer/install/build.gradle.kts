// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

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
    // commons-install brings spring-core for the waits of its readiness polling.
    implementation("io.github.jaeseongs95.commons:commons-install:$commonsVersion")
}

application {
    mainClass = "e2e.Main"
}
