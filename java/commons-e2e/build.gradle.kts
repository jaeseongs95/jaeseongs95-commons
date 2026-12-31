// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    // Not the library conventions: this project is not published. It consumes what the modules publish.
    java
}

repositories {
    mavenCentral()
    val veridgerUser = providers.gradleProperty("GitHubPackagesUsername")
        .orElse(providers.gradleProperty("githubUser"))
        .orElse(providers.environmentVariable("GITHUB_ACTOR"))
        .orNull
    val veridgerPass = providers.gradleProperty("GitHubPackagesPassword")
        .orElse(providers.gradleProperty("githubToken"))
        .orElse(providers.environmentVariable("GITHUB_TOKEN"))
        .orNull
    if (!veridgerUser.isNullOrBlank() && !veridgerPass.isNullOrBlank()) {
        maven {
            name = "VeridgerPackages"
            url = uri("https://maven.pkg.github.com/jaeseongs95/veridger")
            credentials {
                username = veridgerUser
                password = veridgerPass
            }
            content { includeGroup("org.veridger") }
        }
    }
    val veridgerLocalRepo = providers.gradleProperty("veridgerLocalRepository").orNull
    if (!veridgerLocalRepo.isNullOrBlank()) {
        val localRepoDir = rootDir.toPath().resolve(veridgerLocalRepo).normalize()
        maven {
            name = "VeridgerLocal"
            url = localRepoDir.toUri()
            content { includeGroup("org.veridger") }
        }
    }
}

listOf("testCompileClasspath", "testRuntimeClasspath").forEach { configName ->
    configurations.named(configName).configure {
        incoming.beforeResolve {
            val hasVeridgerRepo = repositories.any { repo ->
                if (repo is org.gradle.api.artifacts.repositories.MavenArtifactRepository) {
                    val url = repo.url.toString()
                    if (repo.name == "VeridgerPackages" || repo.name == "VeridgerLocal" || url.contains("maven.pkg.github.com/jaeseongs95/veridger")) {
                        true
                    } else {
                        val isCentral = repo.name == org.gradle.api.artifacts.ArtifactRepositoryContainer.DEFAULT_MAVEN_CENTRAL_REPO_NAME &&
                            url.startsWith("https://repo.maven.apache.org/maven2")
                        val isPluginPortal = url.startsWith("https://plugins.gradle.org/m2")
                        !isCentral && !isPluginPortal
                    }
                } else {
                    false
                }
            }
            if (!hasVeridgerRepo) {
                throw org.gradle.api.GradleException(
                    "Cannot resolve test dependency org.veridger:ledger-test-adapter without repository access. " +
                        "Configure GitHub Packages credentials with read:packages " +
                        "(Gradle properties githubUser/githubToken or GitHubPackagesUsername/GitHubPackagesPassword, " +
                        "or env vars GITHUB_ACTOR/GITHUB_TOKEN), pass -PveridgerLocalRepository=<dir>, " +
                        "or provide a custom Maven repository via --init-script. See docs/TESTING.md for details.",
                )
            }
        }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(platform(libs.jackson.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testImplementation(gradleTestKit())
    // Veridger JUnit 5 test adapter (test-only); the builds under test take commons-test from the repository.
    testImplementation(libs.veridger.test.adapter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

// Every published module, by task path: no other project's model is touched.
val publishTasks = listOf(
    "base", "files", "crypto", "process", "json", "database", "migration", "spring", "server", "test", "gradle",
).map { ":commons-$it:publishAllPublicationsToE2eRepository" }
val e2eRepository = layout.settingsDirectory.dir("build/e2e-repository")

tasks.test {
    useJUnitPlatform()
    dependsOn(publishTasks)
    systemProperty("commons.e2e.repository", e2eRepository.asFile.toURI().toString())
    systemProperty("commons.e2e.version", project.version.toString())
    systemProperty("commons.e2e.springBootVersion", libs.versions.springBoot.get())
    // The builds under test download from repositories and start processes, and what was published is not an input Gradle tracks here.
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("the test runs real builds against the published artifacts") { true }
}
