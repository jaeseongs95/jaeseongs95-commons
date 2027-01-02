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
    implementation("io.github.jaeseongs95.commons:commons-secure-files:$commonsVersion")
}

application {
    mainClass = "e2e.Main"
    // The module calls the system where the access to a file is an access control list.
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
