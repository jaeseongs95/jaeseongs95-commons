// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ArtifactRepositoryContainer;
import org.gradle.api.artifacts.repositories.ArtifactRepository;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.ProviderFactory;

/**
 * Single source of truth for resolving the test-only {@code org.veridger:ledger-test-adapter}
 * dependency across both published library modules and {@code commons-e2e}.
 * Checks both project repositories and settings-level {@code dependencyResolutionManagement}
 * repositories (recorded by {@link VeridgerSettingsPlugin}) without ever throwing on null URLs.
 */
public final class VeridgerTestRepositoryPlugin implements Plugin<Project> {
    static final String SETTINGS_REPO_PROPERTY = "veridgerSettingsRepoPresent";
    static final String PACKAGES_REPO_NAME = "VeridgerPackages";
    static final String LOCAL_REPO_NAME = "VeridgerLocal";
    static final String VERIDGER_PACKAGES_HOST = "maven.pkg.github.com/jaeseongs95/veridger";

    /** Creates the plugin; instantiated by Gradle. */
    public VeridgerTestRepositoryPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getRepositories().mavenCentral();
        ProviderFactory providers = project.getProviders();
        String veridgerUser = providers.gradleProperty("GitHubPackagesUsername")
                .orElse(providers.gradleProperty("githubUser"))
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .getOrNull();
        String veridgerPass = providers.gradleProperty("GitHubPackagesPassword")
                .orElse(providers.gradleProperty("githubToken"))
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .getOrNull();
        if (veridgerUser != null && !veridgerUser.isBlank() && veridgerPass != null && !veridgerPass.isBlank()) {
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
        String veridgerLocalRepo = providers.gradleProperty("veridgerLocalRepository").getOrNull();
        if (veridgerLocalRepo != null && !veridgerLocalRepo.isBlank()) {
            Path localRepoDir = project.getRootDir().toPath().resolve(veridgerLocalRepo).normalize();
            URI localRepoUri = localRepoDir.toUri();
            project.getRepositories().maven(repository -> {
                repository.setName(LOCAL_REPO_NAME);
                repository.setUrl(localRepoUri);
                repository.content(content -> content.includeGroup("org.veridger"));
            });
        }
        project.getPlugins().withType(JavaPlugin.class, _ -> {
            for (String configName : List.of(
                    JavaPlugin.TEST_COMPILE_CLASSPATH_CONFIGURATION_NAME,
                    JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME)) {
                project.getConfigurations().named(configName).configure(config ->
                        config.getIncoming().beforeResolve(_ -> {
                            boolean settingsHasRepo =
                                    project.getRootProject().getExtensions().getExtraProperties().has(SETTINGS_REPO_PROPERTY)
                                            && Boolean.TRUE.equals(project.getRootProject().getExtensions().getExtraProperties().get(SETTINGS_REPO_PROPERTY));
                            boolean projectHasRepo = project.getRepositories().stream()
                                    .anyMatch(VeridgerTestRepositoryPlugin::isVeridgerCapable);
                            if (!settingsHasRepo && !projectHasRepo) {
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

    static boolean isVeridgerCapable(ArtifactRepository repo) {
        if (!(repo instanceof MavenArtifactRepository maven)) {
            return false;
        }
        String name = maven.getName();
        if (PACKAGES_REPO_NAME.equals(name) || LOCAL_REPO_NAME.equals(name)) {
            return true;
        }
        URI uri = maven.getUrl();
        if (uri == null) {
            return false;
        }
        String url = uri.toString();
        if (url.contains(VERIDGER_PACKAGES_HOST)) {
            return true;
        }
        boolean isCentral = ArtifactRepositoryContainer.DEFAULT_MAVEN_CENTRAL_REPO_NAME.equals(name)
                && url.startsWith("https://repo.maven.apache.org/maven2");
        boolean isPluginPortal = url.startsWith("https://plugins.gradle.org/m2");
        return !isCentral && !isPluginPortal;
    }
}
