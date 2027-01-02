// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    `java-library`
    // The versions are stated in the settings (pluginManagement).
    id("io.github.jaeseongs95.commons.test-conventions")
    id("io.github.jaeseongs95.commons.coverage")
    id("io.github.jaeseongs95.commons.coverage-aggregate")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    // A suite takes its JUnit from the platform of implementation.
    implementation(platform("org.springframework.boot:spring-boot-dependencies:${providers.gradleProperty("springBootVersion").get()}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

testSuites {
    suite("integrationTest")
    split("test", "slowTest", "slow") {}
}

tasks.named<JacocoReport>("jacocoAggregateReport") {
    val xml = reports.xml.outputLocation
    doLast {
        println("e2e.aggregate.covered=" + xml.get().asFile.readText().contains("e2e/Greeting"))
    }
}
