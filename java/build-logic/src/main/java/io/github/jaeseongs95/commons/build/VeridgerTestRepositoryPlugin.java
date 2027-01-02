// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ArtifactRepositoryContainer;
import org.gradle.api.artifacts.repositories.ArtifactRepository;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.initialization.resolve.RepositoriesMode;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildServiceRegistration;

/**
 * Single source of truth for resolving the test-only {@code org.veridger:ledger-test-adapter}
 * dependency across both published library modules and {@code commons-e2e}.
 * Respects Gradle 9 {@link RepositoriesMode} and reads settings-level state through
 * {@link VeridgerRepositoryService} without cross-project property access or null-URL crashes.
 */
public final class VeridgerTestRepositoryPlugin implements Plugin<Project> {
    static final String PACKAGES_REPO_NAME = "VeridgerPackages";
    static final String LOCAL_REPO_NAME = "VeridgerLocal";
    static final String VERIDGER_PACKAGES_HOST = "maven.pkg.github.com/jaeseongs95/veridger";

    /** Creates the plugin; instantiated by Gradle. */
    public VeridgerTestRepositoryPlugin() {
    }

    @Override
    public void apply(Project project) {
        SettingsState state = readSettingsState(project);
        RepositoriesMode mode = state.mode();
        boolean settingsHasRepo = state.settingsHasRepo();

        ProviderFactory providers = project.getProviders();
        String veridgerUser = providers.gradleProperty("GitHubPackagesUsername")
                .orElse(providers.gradleProperty("githubUser"))
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .getOrNull();
        String veridgerPass = providers.gradleProperty("GitHubPackagesPassword")
                .orElse(providers.gradleProperty("githubToken"))
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .getOrNull();
        boolean hasPackagesCreds = veridgerUser != null && !veridgerUser.isBlank()
                && veridgerPass != null && !veridgerPass.isBlank();
        String veridgerLocalRepo = providers.gradleProperty("veridgerLocalRepository").getOrNull();
        boolean hasLocalRepo = veridgerLocalRepo != null && !veridgerLocalRepo.isBlank();

        boolean useSettingsOnly = mode == RepositoriesMode.FAIL_ON_PROJECT_REPOS
                || mode == RepositoriesMode.PREFER_SETTINGS;

        if (!useSettingsOnly && (hasPackagesCreds || hasLocalRepo || !settingsHasRepo)) {
            project.getRepositories().mavenCentral();
            if (hasPackagesCreds) {
                project.getRepositories().maven(repository -> {
                    repository.setName(PACKAGES_REPO_NAME);
                    repository.setUrl("https://" + VERIDGER_PACKAGES_HOST);
                    repository.credentials(credentials -> {
                        credentials.setUsername(veridgerUser);
                        credentials.setPassword(veridgerPass);
                    });
                    repository.content(content -> content.includeGroup("org.veridger"));
                });
            }
            if (hasLocalRepo) {
                Path localRepoDir = project.getRootDir().toPath().resolve(veridgerLocalRepo).normalize();
                URI localRepoUri = localRepoDir.toUri();
                project.getRepositories().maven(repository -> {
                    repository.setName(LOCAL_REPO_NAME);
                    repository.setUrl(localRepoUri);
                    repository.content(content -> content.includeGroup("org.veridger"));
                });
            }
        }

        project.getPlugins().withType(JavaPlugin.class, _ -> {
            for (String configName : List.of(
                    JavaPlugin.TEST_COMPILE_CLASSPATH_CONFIGURATION_NAME,
                    JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME)) {
                project.getConfigurations().named(configName).configure(config ->
                        config.getIncoming().beforeResolve(_ -> {
                            boolean effective = useSettingsOnly
                                    ? settingsHasRepo
                                    : (project.getRepositories().isEmpty()
                                            ? settingsHasRepo
                                            : project.getRepositories().stream().anyMatch(VeridgerTestRepositoryPlugin::isVeridgerCapable));
                            if (!effective) {
                                throw new GradleException(
                                        "Cannot resolve test dependency org.veridger:ledger-test-adapter without repository access. "
                                                + "Configure GitHub Packages credentials with read:packages "
                                                + "(Gradle properties githubUser/githubToken or GitHubPackagesUsername/GitHubPackagesPassword, "
                                                + "or env vars GITHUB_ACTOR/GITHUB_TOKEN), pass -PveridgerLocalRepository=<dir>, "
                                                + "or provide a custom Maven repository via --init-script. See ../docs/TESTING.md for details.");
                            }
                        }));
            }
        });
    }

    private static SettingsState readSettingsState(Project project) {
        BuildServiceRegistration<?, ?> registration = project.getGradle().getSharedServices()
                .getRegistrations().findByName(VeridgerSettingsPlugin.SERVICE_NAME);
        if (registration != null && registration.getParameters() instanceof VeridgerRepositoryService.Parameters params) {
            return new SettingsState(
                    params.getRepositoriesMode().getOrElse(RepositoriesMode.PREFER_PROJECT),
                    params.getSettingsHasVeridgerRepo().getOrElse(false));
        }
        return new SettingsState(RepositoriesMode.PREFER_PROJECT, false);
    }

    private record SettingsState(RepositoriesMode mode, boolean settingsHasRepo) {
    }

    static boolean isVeridgerCapable(ArtifactRepository repo) {
        if (!(repo instanceof MavenArtifactRepository maven)) {
            return false;
        }
        // Gradle declares the URL of a repository as never null, but one that was given no URL answers null.
        String url = Objects.toString(maven.getUrl(), "");
        if (url.isEmpty()) {
            return false;
        }
        String name = maven.getName();
        if (PACKAGES_REPO_NAME.equals(name) || LOCAL_REPO_NAME.equals(name)) {
            return true;
        }
        if (url.contains(VERIDGER_PACKAGES_HOST)) {
            return true;
        }
        boolean isCentral = ArtifactRepositoryContainer.DEFAULT_MAVEN_CENTRAL_REPO_NAME.equals(name)
                && url.startsWith("https://repo.maven.apache.org/maven2");
        boolean isPluginPortal = url.startsWith("https://plugins.gradle.org/m2");
        return !isCentral && !isPluginPortal;
    }
}
