// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    `java-gradle-plugin`
}

group = "io.github.jaeseongs95.commons"

repositories {
    mavenCentral()
    // The test adapter alone comes from GitHub Packages or a local repository, with the properties the shared modules read.
    val user = providers.gradleProperty("GitHubPackagesUsername").orElse(providers.gradleProperty("githubUser")).orElse(providers.environmentVariable("GITHUB_ACTOR"))
    val token = providers.gradleProperty("GitHubPackagesPassword").orElse(providers.gradleProperty("githubToken")).orElse(providers.environmentVariable("GITHUB_TOKEN"))
    if (user.isPresent && token.isPresent) {
        maven {
            url = uri("https://maven.pkg.github.com/jaeseongs95/veridger")
            credentials {
                username = user.get()
                password = token.get()
            }
            content { includeGroup("org.veridger") }
        }
    }
    providers.gradleProperty("veridgerLocalRepository").orNull?.let { local ->
        maven {
            url = uri(rootDir.resolve("..").resolve(local))
            content { includeGroup("org.veridger") }
        }
    }
}

gradlePlugin {
    plugins {
        // Every shared module applies this one plugin and states only its own dependencies.
        register("commonsLibrary") {
            id = "io.github.jaeseongs95.commons.library"
            implementationClass = "io.github.jaeseongs95.commons.build.CommonsLibraryPlugin"
        }
        // The report of all modules that the root project makes is the plugin commons-gradle publishes, compiled from the same sources (sharedSources below).
        register("coverageAggregate") {
            id = "io.github.jaeseongs95.commons.coverage-aggregate"
            implementationClass = "io.github.jaeseongs95.commons.gradle.CoverageAggregatePlugin"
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

// The shared modules use the plugins that commons-gradle publishes, compiled here from the same sources: a build cannot apply a plugin of one of its own modules. Mutation testing, which needs
// the PIT plugin, is left out. Of the files and base modules, which commons-gradle depends on, only the sources those plugins use are taken.
val sharedSources = tasks.register<Sync>("sharedSources") {
    description = "Copies the sources of the files and base modules that the shared plugins use."
    from("../commons-files/src/main/java") {
        include("**/files/FileNames.java", "**/files/PathText.java")
    }
    from("../commons-base/src/main/java") {
        include("**/base/XmlReaders.java")
    }
    into(layout.buildDirectory.dir("shared-sources"))
}

sourceSets {
    main {
        java {
            srcDir("../commons-gradle/src/main/java")
            srcDir(sharedSources)
            exclude("**/MutationTesting*.java", "**/PitestWiring.java")
        }
    }
}

dependencies {
    // The nullness annotations of those sources, read only when compiling.
    compileOnly(platform(libs.spring.boot.bom))
    compileOnly("org.jspecify:jspecify")
    testImplementation(platform("org.junit:junit-bom:6.0.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation(gradleTestKit())
    testImplementation(libs.veridger.test.adapter)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.test {
    useJUnitPlatform()
    // The tests do not inherit the tokens of the pipeline.
    environment.keys.removeIf { name -> listOf("GITHUB_TOKEN", "GH_TOKEN", "ACTIONS_RUNTIME_TOKEN", "ACTIONS_ID_TOKEN_REQUEST_TOKEN").any { it.equals(name, ignoreCase = true) } }
}
