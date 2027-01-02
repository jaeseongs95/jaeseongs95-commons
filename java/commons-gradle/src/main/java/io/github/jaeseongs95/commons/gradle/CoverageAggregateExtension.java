// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.file.ConfigurableFileCollection;

/** The extension {@code coverageAggregate} of {@link CoverageAggregatePlugin}. */
public interface CoverageAggregateExtension {
    /**
     * Execution data files the report reads besides those of the modules of this build, such as the files that the test runs of other machines left and a pipeline brought here.
     *
     * @return file collection of {@code .exec} files
     */
    ConfigurableFileCollection getExecutionData();
}
