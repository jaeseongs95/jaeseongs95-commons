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
    implementation("io.github.jaeseongs95.commons:commons-base:$commonsVersion")
    implementation("io.github.jaeseongs95.commons:commons-json:$commonsVersion")
}

application {
    mainClass = "e2e.Main"
}
