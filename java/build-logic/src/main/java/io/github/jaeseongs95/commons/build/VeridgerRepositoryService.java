// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import org.gradle.api.initialization.resolve.RepositoriesMode;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;

/**
 * Shared build service carrying the evaluated settings-level {@link RepositoriesMode} and whether
 * {@code dependencyResolutionManagement.repositories} declares a repository capable of serving
 * {@code org.veridger:ledger-test-adapter}, avoiding cross-project state access under Gradle 9
 * Isolated Projects.
 */
public abstract class VeridgerRepositoryService implements BuildService<VeridgerRepositoryService.Parameters> {
    /** Immutable settings metadata passed when registering the service. */
    public interface Parameters extends BuildServiceParameters {
        /** The finalized settings-level {@link RepositoriesMode}. */
        Property<RepositoriesMode> getRepositoriesMode();

        /** Whether settings repositories include a Veridger-capable Maven repository. */
        Property<Boolean> getSettingsHasVeridgerRepo();
    }

    /** Creates the service; instantiated by Gradle. */
    public VeridgerRepositoryService() {
    }
}
