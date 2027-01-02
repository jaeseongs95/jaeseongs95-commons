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
    // commons-http does not bring Apache HttpClient: a consumer of PinnedHttpGet declares it, at the version of the BOM the module was built with.
    implementation(platform("org.springframework.boot:spring-boot-dependencies:${providers.gradleProperty("springBootVersion").get()}"))
    implementation("io.github.jaeseongs95.commons:commons-http:$commonsVersion")
    implementation("org.apache.httpcomponents.client5:httpclient5")
}

application {
    mainClass = "e2e.Main"
}
