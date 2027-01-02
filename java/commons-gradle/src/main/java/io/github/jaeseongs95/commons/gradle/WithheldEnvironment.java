// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.Project;
import org.gradle.process.JavaForkOptions;

/**
 * The environment variables of the build that a JVM running tests must not inherit: the tokens the pipeline gives the build to download and publish. {@code <prefix>.test.withheldEnvironment}
 * lists the names (comma separated, {@code <prefix>} is {@code commons.propertyPrefix}); when it is given it replaces {@link #DEFAULT_NAMES}. Names are compared without regard to case,
 * as Windows holds them.
 */
public final class WithheldEnvironment {
    /** The variables withheld unless the build lists its own. */
    public static final List<String> DEFAULT_NAMES = List.of("GITHUB_TOKEN", "GH_TOKEN", "ACTIONS_RUNTIME_TOKEN", "ACTIONS_ID_TOKEN_REQUEST_TOKEN");

    private WithheldEnvironment() {
    }

    /**
     * Takes the withheld variables out of the environment of a forked JVM as it is configured now; a variable the build script adds later is its own statement and stays.
     *
     * @param project the project whose properties list the names
     * @param task the task that forks the JVM
     */
    public static void remove(Project project, JavaForkOptions task) {
        List<String> names = new ConsumerSettings(project.getProviders()).list("test.withheldEnvironment", DEFAULT_NAMES);
        task.getEnvironment().keySet().removeIf(variable -> names.stream().anyMatch(variable::equalsIgnoreCase));
    }
}
