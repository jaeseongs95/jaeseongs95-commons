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
    implementation(platform("org.springframework.boot:spring-boot-dependencies:${providers.gradleProperty("springBootVersion").get()}"))
    implementation("io.github.jaeseongs95.commons:commons-test-spring:$commonsVersion")
    // BindFailureText reads the failure of the binder of Spring Boot; no Spring MVC and no servlet API are declared.
    implementation("org.springframework.boot:spring-boot")
}

application {
    mainClass = "e2e.Main"
}
