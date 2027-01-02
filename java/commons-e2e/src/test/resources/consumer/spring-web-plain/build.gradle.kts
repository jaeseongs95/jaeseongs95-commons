// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

// An application that has spring-web but neither Web MVC nor the servlet API.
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
    implementation("io.github.jaeseongs95.commons:commons-spring:$commonsVersion")
    implementation("org.springframework:spring-web")
}

application {
    mainClass = "e2e.Main"
}
