// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    `java-gradle-plugin`
}

group = "io.github.jaeseongs95.commons"

repositories {
    mavenCentral()
}

gradlePlugin {
    plugins {
        // Every shared module applies this one plugin and states only its own dependencies.
        register("commonsLibrary") {
            id = "io.github.jaeseongs95.commons.library"
            implementationClass = "io.github.jaeseongs95.commons.build.CommonsLibraryPlugin"
        }
        register("veridgerTestRepository") {
            id = "io.github.jaeseongs95.commons.veridger-test-repository"
            implementationClass = "io.github.jaeseongs95.commons.build.VeridgerTestRepositoryPlugin"
        }
        register("veridgerSettings") {
            id = "io.github.jaeseongs95.commons.veridger-settings"
            implementationClass = "io.github.jaeseongs95.commons.build.VeridgerSettingsPlugin"
        }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.0.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation(gradleTestKit())
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.test {
    useJUnitPlatform()
}
