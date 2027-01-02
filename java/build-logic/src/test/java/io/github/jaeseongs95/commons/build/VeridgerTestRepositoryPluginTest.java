// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.gradle.api.Project;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Unit and TestKit verification for {@link VeridgerSettingsPlugin} and {@link VeridgerTestRepositoryPlugin}. */
@VeridgerKind("INT")
class VeridgerTestRepositoryPluginTest {
    private static final String GUIDANCE = "Cannot resolve test dependency org.veridger:ledger-test-adapter without repository access.";

    @Test
    @VeridgerCase("CF-TC-INT-0068")
    void isVeridgerCapableChecksNullUrlBeforeNameAndExcludesCentralAndPluginPortal() {
        Project project = ProjectBuilder.builder().build();
        MavenArtifactRepository nullNamedPackages = project.getRepositories().maven(repo ->
                repo.setName(VeridgerTestRepositoryPlugin.PACKAGES_REPO_NAME));
        assertFalse(VeridgerTestRepositoryPlugin.isVeridgerCapable(nullNamedPackages));

        MavenArtifactRepository nullNamedLocal = project.getRepositories().maven(repo ->
                repo.setName(VeridgerTestRepositoryPlugin.LOCAL_REPO_NAME));
        assertFalse(VeridgerTestRepositoryPlugin.isVeridgerCapable(nullNamedLocal));

        MavenArtifactRepository central = project.getRepositories().mavenCentral();
        assertFalse(VeridgerTestRepositoryPlugin.isVeridgerCapable(central));

        MavenArtifactRepository portal = project.getRepositories().maven(repo -> {
            repo.setName("Portal");
            repo.setUrl("https://plugins.gradle.org/m2");
        });
        assertFalse(VeridgerTestRepositoryPlugin.isVeridgerCapable(portal));

        MavenArtifactRepository validCustom = project.getRepositories().maven(repo -> {
            repo.setName("Custom");
            repo.setUrl(URI.create("https://example.org/maven"));
        });
        assertTrue(VeridgerTestRepositoryPlugin.isVeridgerCapable(validCustom));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0069")
    void failOnProjectReposAcceptsSettingsRepoAndFailsWithGuidanceWithoutRepo(@TempDir Path dir) throws IOException {
        Path repoDir = Files.createDirectories(dir.resolve("local-repo"));
        writeConsumerProject(dir,
                """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
                    repositories {
                        mavenCentral()
                        maven {
                            url = uri("%s")
                            content { includeGroup("org.veridger") }
                        }
                    }
                }
                """.formatted(repoDir.toUri().toString().replace("\\", "\\\\")),
                false);
        BuildResult ok = runner(dir, "checkRepo").build();
        assertTrue(ok.getOutput().contains("BUILD SUCCESSFUL"));

        Path missing = Files.createDirectories(dir.resolve("missing"));
        writeConsumerProject(missing,
                """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
                    repositories {
                        mavenCentral()
                    }
                }
                """,
                false);
        BuildResult fail = runner(missing, "checkRepo").buildAndFail();
        assertTrue(fail.getOutput().contains(GUIDANCE), fail.getOutput());
        assertFalse(fail.getOutput().contains("InvalidUserCodeException"), fail.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0070")
    void preferSettingsIgnoresProjectRepositoriesWhenCheckingAvailability(@TempDir Path dir) throws IOException {
        Path repoDir = Files.createDirectories(dir.resolve("local-repo"));
        writeConsumerProject(dir,
                """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.PREFER_SETTINGS
                    repositories {
                        mavenCentral()
                        maven { url = uri("%s") }
                    }
                }
                """.formatted(repoDir.toUri().toString().replace("\\", "\\\\")),
                false);
        assertTrue(runner(dir, "checkRepo").build().getOutput().contains("BUILD SUCCESSFUL"));

        Path missing = Files.createDirectories(dir.resolve("missing"));
        writeConsumerProject(missing,
                """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.PREFER_SETTINGS
                    repositories {
                        mavenCentral()
                    }
                }
                """,
                true);
        BuildResult fail = runner(missing, "checkRepo").buildAndFail();
        assertTrue(fail.getOutput().contains(GUIDANCE), fail.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0071")
    void preferProjectFailsWhenProjectReposOverrideSettingsVeridgerRepo(@TempDir Path dir) throws IOException {
        Path repoDir = Files.createDirectories(dir.resolve("local-repo"));
        writeConsumerProject(dir,
                """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.PREFER_PROJECT
                    repositories {
                        mavenCentral()
                        maven { url = uri("%s") }
                    }
                }
                """.formatted(repoDir.toUri().toString().replace("\\", "\\\\")),
                true);
        BuildResult overridden = runner(dir, "checkRepo").buildAndFail();
        assertTrue(overridden.getOutput().contains(GUIDANCE), overridden.getOutput());

        BuildResult withLocalProp = runner(dir, "checkRepo", "-PveridgerLocalRepository=" + repoDir).build();
        assertTrue(withLocalProp.getOutput().contains("BUILD SUCCESSFUL"));

        Map<String, String> withCreds = cleanEnvironment();
        withCreds.put("GITHUB_ACTOR", "test-user");
        withCreds.put("GITHUB_TOKEN", "test-token");
        BuildResult withEnvCreds = runner(dir, withCreds, "checkRepo").build();
        assertTrue(withEnvCreds.getOutput().contains("BUILD SUCCESSFUL"));
    }

    private static GradleRunner runner(Path dir, String... args) {
        return runner(dir, cleanEnvironment(), args);
    }

    private static GradleRunner runner(Path dir, Map<String, String> env, String... args) {
        return GradleRunner.create()
                .withProjectDir(dir.toFile())
                .withPluginClasspath()
                .withEnvironment(env)
                .withArguments(List.of(args))
                .forwardOutput();
    }

    private static Map<String, String> cleanEnvironment() {
        Map<String, String> env = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : System.getenv().entrySet()) {
            String key = entry.getKey().toUpperCase(Locale.ROOT);
            if ("GITHUB_ACTOR".equals(key)
                    || "GITHUB_TOKEN".equals(key)
                    || "GRADLE_USER_HOME".equals(key)
                    || key.startsWith("ORG_GRADLE_PROJECT_")) {
                continue;
            }
            env.put(entry.getKey(), entry.getValue());
        }
        return env;
    }

    private static void writeConsumerProject(Path dir, String drmBlock, boolean addProjectCentral) throws IOException {
        Files.writeString(dir.resolve("settings.gradle.kts"),
                """
                plugins {
                    id("io.github.jaeseongs95.commons.veridger-settings")
                }
                rootProject.name = "consumer"
                %s
                """.formatted(drmBlock));
        String extraRepo = addProjectCentral ? "repositories { mavenCentral() }" : "";
        Files.writeString(dir.resolve("build.gradle.kts"),
                """
                plugins {
                    `java-library`
                    id("io.github.jaeseongs95.commons.veridger-test-repository")
                }
                %s
                tasks.register("checkRepo") {
                    doLast {
                        configurations.named("testCompileClasspath").get().incoming.files.files
                    }
                }
                """.formatted(extraRepo));
    }
}
