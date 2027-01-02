// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;

import org.gradle.api.tasks.JavaExec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a test JVM does not inherit, and the limits of the parallel settings. */
@VeridgerKind("UNIT")
class TestRunSettingsTest {
    @TempDir
    Path folder;

    // TODO-CASE The pipeline tokens are taken out of a forked JVM's environment, in any case of the name, and nothing else is.
    @Test
    void thePipelineTokensAreTakenOutOfTheEnvironment() {
        var project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
        JavaExec task = project.getTasks().register("run", JavaExec.class).get();
        task.environment("Github_Token", "x");
        task.environment("ACTIONS_RUNTIME_TOKEN", "x");
        task.environment("KEPT_VALUE", "y");

        WithheldEnvironment.remove(project, task);

        assertFalse(task.getEnvironment().containsKey("Github_Token"));
        assertFalse(task.getEnvironment().containsKey("ACTIONS_RUNTIME_TOKEN"));
        assertEquals("y", task.getEnvironment().get("KEPT_VALUE"));
    }

    // TODO-CASE Running classes at the same time needs at least one thread.
    @Test
    void lessThanOneThreadIsRefused() {
        var project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
        var task = project.getTasks().register("suite", org.gradle.api.tasks.testing.Test.class).get();

        assertThrows(IllegalArgumentException.class, () -> ConcurrentClasses.fixed(task, 0));
    }
}
