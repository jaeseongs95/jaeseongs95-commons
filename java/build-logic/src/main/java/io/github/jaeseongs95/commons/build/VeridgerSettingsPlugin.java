// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import org.gradle.api.Plugin;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.resolve.RepositoriesMode;

/**
 * Records settings-level {@code dependencyResolutionManagement} repository mode and whether a
 * repository capable of serving {@code org.veridger:ledger-test-adapter} is declared (including
 * custom repositories added via Gradle {@code --init-script} {@code beforeSettings}) in a shared
 * {@link VeridgerRepositoryService} compatible with Gradle 9 Isolated Projects.
 */
public final class VeridgerSettingsPlugin implements Plugin<Settings> {
    static final String SERVICE_NAME = "veridgerRepositoryService";

    /** Creates the plugin; instantiated by Gradle. */
    public VeridgerSettingsPlugin() {
    }

    @Override
    public void apply(Settings settings) {
        settings.getGradle().settingsEvaluated(evaluated -> {
            RepositoriesMode mode = evaluated.getDependencyResolutionManagement()
                    .getRepositoriesMode()
                    .getOrElse(RepositoriesMode.PREFER_PROJECT);
            boolean present = evaluated.getDependencyResolutionManagement().getRepositories().stream()
                    .anyMatch(VeridgerTestRepositoryPlugin::isVeridgerCapable);
            evaluated.getGradle().getSharedServices().registerIfAbsent(
                    SERVICE_NAME,
                    VeridgerRepositoryService.class,
                    spec -> {
                        spec.getParameters().getRepositoriesMode().set(mode);
                        spec.getParameters().getSettingsHasVeridgerRepo().set(present);
                    });
        });
    }
}
