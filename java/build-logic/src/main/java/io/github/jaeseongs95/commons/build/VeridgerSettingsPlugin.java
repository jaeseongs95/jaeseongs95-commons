// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import org.gradle.api.Plugin;
import org.gradle.api.initialization.Settings;

/**
 * Records whether settings-level {@code dependencyResolutionManagement.repositories} declares a
 * repository capable of serving {@code org.veridger:ledger-test-adapter} (including custom
 * repositories added via Gradle {@code --init-script} {@code beforeSettings}).
 */
public final class VeridgerSettingsPlugin implements Plugin<Settings> {
    /** Creates the plugin; instantiated by Gradle. */
    public VeridgerSettingsPlugin() {
    }

    @Override
    public void apply(Settings settings) {
        settings.getGradle().settingsEvaluated(evaluated -> {
            boolean present = evaluated.getDependencyResolutionManagement().getRepositories().stream()
                    .anyMatch(VeridgerTestRepositoryPlugin::isVeridgerCapable);
            evaluated.getGradle().rootProject(root ->
                    root.getExtensions().getExtraProperties().set(VeridgerTestRepositoryPlugin.SETTINGS_REPO_PROPERTY, present));
        });
    }
}
