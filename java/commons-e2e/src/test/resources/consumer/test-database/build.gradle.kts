// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    java
}

val commonsVersion = providers.gradleProperty("commonsVersion").get()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:${providers.gradleProperty("springBootVersion").get()}"))
    testImplementation("io.github.jaeseongs95.commons:commons-test-database:$commonsVersion")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("com.h2database:h2")
}

tasks.test {
    useJUnitPlatform()
    // A pool refuses a database whose clock is not UTC; H2 takes the zone of the JVM.
    systemProperty("user.timezone", "UTC")
}
