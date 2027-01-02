// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

// The settings of every consumer build: the modules and the plugins come from the repository that the build of this repository published to.
pluginManagement {
    val commonsRepository: String by settings
    val commonsVersion: String by settings
    repositories {
        maven { url = uri(commonsRepository) }
        gradlePluginPortal()
    }
    plugins {
        id("io.github.jaeseongs95.commons.requested-poms") version commonsVersion
        id("io.github.jaeseongs95.commons.database-tests") version commonsVersion
        id("io.github.jaeseongs95.commons.test-conventions") version commonsVersion
        id("io.github.jaeseongs95.commons.coverage") version commonsVersion
        id("io.github.jaeseongs95.commons.coverage-aggregate") version commonsVersion
    }
}

dependencyResolutionManagement {
    val commonsRepository: String by settings
    repositories {
        maven { url = uri(commonsRepository) }
        mavenCentral()
    }
}

rootProject.name = "e2e-consumer"
