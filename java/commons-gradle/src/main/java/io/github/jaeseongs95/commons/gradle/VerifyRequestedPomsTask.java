// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.work.DisableCachingByDefault;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Holds the POMs of the versions that the dependency graphs of the project pushed aside (see {@link RequestedPoms}). They are had, and verified, when the value of its input is computed:
 * while the build is configured with the configuration cache, or before the task runs without it. The task declares no output, so it is part of every build that asks for it.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class VerifyRequestedPomsTask extends DefaultTask {
    /** Creates the task; instantiated by Gradle. */
    public VerifyRequestedPomsTask() {
    }

    /**
     * The POM files.
     *
     * @return configurable file collection of requested POM files to verify
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public abstract ConfigurableFileCollection getPoms();

    /** Logs the number of verified POMs that were not selected by dependency resolution. */
    @TaskAction
    public void report() {
        getLogger().info("Verified {} POMs of versions the dependency graphs did not select", getPoms().getFiles().size());
    }
}
