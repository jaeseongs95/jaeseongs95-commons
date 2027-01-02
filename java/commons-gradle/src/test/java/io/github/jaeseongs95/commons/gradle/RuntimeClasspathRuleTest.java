// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;

import org.gradle.api.GradleException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which rule of the run time class path check wins. */
@VeridgerKind("UNIT")
class RuntimeClasspathRuleTest {
    @TempDir
    Path folder;

    private VerifyRuntimeClasspathTask task(List<String> forbidden, List<String> allowed, String... artifacts) {
        var project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
        VerifyRuntimeClasspathTask task = project.getTasks().register("verify", VerifyRuntimeClasspathTask.class).get();
        task.getModuleName().set("m");
        task.getForbidden().set(forbidden);
        task.getAllowed().set(allowed);
        task.getRuntimeArtifacts().set(List.of(artifacts));
        return task;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0470")
    void aForbiddenGroupCoversItsSubgroupsUnlessTheModuleIsAllowed() {
        VerifyRuntimeClasspathTask task = task(List.of("org.a"), List.of("org.a.b:ok"), "org.a.b:ok:1", "org.a.b:no:1", "org.ab:x:1");

        GradleException refused = assertThrows(GradleException.class, task::verify);

        assertEquals("forbidden runtime dependencies: [m: org.a.b:no:1]", refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0471")
    void anAllowedGroupDoesNotLiftAForbiddenModule() {
        VerifyRuntimeClasspathTask task = task(List.of("org.a", "org.a:bad"), List.of("org.a"), "org.a:bad:1", "org.a:fine:1");

        GradleException refused = assertThrows(GradleException.class, task::verify);

        assertEquals("forbidden runtime dependencies: [m: org.a:bad:1]", refused.getMessage());
    }

    // TODO-CASE a check with neither a forbidden rule nor a forbidden project fails instead of passing
    @Test
    void aCheckWithoutARuleFails() {
        VerifyRuntimeClasspathTask task = task(List.of(), List.of("org.a"), "org.a:b:1");

        GradleException refused = assertThrows(GradleException.class, task::verify);

        assertEquals("m has no rule of the run time class path, so nothing would be refused: state commons.runtimeClasspath.forbidden or commons.runtimeClasspath.forbiddenProjects",
                refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0472")
    void aForbiddenProjectAndAMalformedRuleAreRefused() {
        VerifyRuntimeClasspathTask task = task(List.of(), List.of());
        task.getForbiddenProjects().set(List.of(":support"));
        task.getRuntimeProjects().set(List.of(":support", ":core"));
        assertEquals("forbidden runtime dependencies: [m: project :support]", assertThrows(GradleException.class, task::verify).getMessage());

        task.getRuntimeProjects().set(List.of(":core"));
        assertDoesNotThrow(task::verify);
        task.getForbidden().set(List.of("org.a:b:1"));
        assertThrows(GradleException.class, task::verify);
    }
}
