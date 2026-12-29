// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

/**
 * Which POMs {@code verifyRequestedPoms} asks for, in a project of one Java library whose repository is a folder of the test. That the verification refuses them is shown in a real build
 * (VerifyRequestedPomsBuildTest).
 *
 * <pre>
 * Case                                   Declarations                              POMs
 * a version a constraint pushed aside    lib:1.0, constraint lib:2.0               lib-1.0.pom
 * every declared version is selected     lib:2.0                                   none
 * </pre>
 */
class RequestedPomsTest {
    @TempDir
    Path folder;

    /**
     * The Gradle user home of the project. Resolving a configuration keeps a file of the results open there ({@code .tmp/gradle*.bin}) until the build session ends, which the session of a
     * {@link ProjectBuilder} project never does: a folder that is not removed after the case, so that a system which keeps an open file from being deleted does not fail it.
     */
    @TempDir(cleanup = CleanupMode.NEVER)
    Path gradleUserHome;

    private Project project(String declared, String constrained) throws IOException {
        for (String version : List.of("1.0", "2.0")) {
            Path module = Files.createDirectories(folder.resolve("repository/fixture/requested/lib/" + version));
            Files.writeString(module.resolve("lib-" + version + ".pom"), """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project xmlns="http://maven.apache.org/POM/4.0.0">
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>fixture.requested</groupId>
                      <artifactId>lib</artifactId>
                      <version>VERSION</version>
                    </project>
                    """.replace("VERSION", version));
            Files.writeString(module.resolve("lib-" + version + ".jar"), "jar " + version);
        }
        Project project = ProjectBuilder.builder().withProjectDir(Files.createDirectories(folder.resolve("project")).toFile())
                .withGradleUserHomeDir(gradleUserHome.toFile()).build();
        project.getRepositories().maven(repository -> repository.setUrl(folder.resolve("repository").toUri()));
        project.getPluginManager().apply("java-library");
        project.getPluginManager().apply(RequestedPomsPlugin.class);
        project.getDependencies().add("implementation", declared);
        if (constrained != null) {
            project.getDependencies().getConstraints().add("implementation", constrained);
        }
        return project;
    }

    private static List<String> poms(Project project) {
        VerifyRequestedPomsTask task = (VerifyRequestedPomsTask) project.getTasks().getByName(RequestedPomsPlugin.TASK);
        return task.getPoms().getFiles().stream().map(File::getName).toList();
    }

    @Test
    void theVersionAConstraintPushedAsideIsAskedFor() throws IOException {
        assertEquals(List.of("lib-1.0.pom"), poms(project("fixture.requested:lib:1.0", "fixture.requested:lib:2.0")));
    }

    @Test
    void aSelectedVersionIsNotAskedForAgain() throws IOException {
        assertEquals(List.of(), poms(project("fixture.requested:lib:2.0", null)));
    }
}
