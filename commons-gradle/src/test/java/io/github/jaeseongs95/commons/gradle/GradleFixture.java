// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.function.ThrowingSupplier;

/**
 * A Gradle build in a folder of a test, run with Gradle TestKit (<a href="https://docs.gradle.org/current/userguide/test_kit.html">user guide</a>). The plugins of this module are on its plugin
 * class path, and it has the version catalog of this repository, copied.
 */
final class GradleFixture {
    /** The deadline of a build: a build that is not finished by then is stuck. The first build of a checkout takes the time its downloads take. */
    private static final Duration DEADLINE = Duration.ofMinutes(15);

    /** The catalog of this repository; a test runs in the folder of its module. */
    private static final Path CATALOG = Path.of("..", "gradle", "libs.versions.toml");

    /** The Gradle user home of these builds. It outlives a test run, so what one of them downloaded is there for the next. */
    private static final Path USER_HOME = Path.of("build", "test-kit").toAbsolutePath();

    private final Path project;

    GradleFixture(Path project) throws IOException {
        this.project = project;
        write("gradle/libs.versions.toml", Files.readString(CATALOG));
    }

    void write(String relative, String content) throws IOException {
        Path file = project.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    Path resolve(String relative) {
        return project.resolve(relative);
    }

    /** Runs a build that must succeed. */
    BuildResult succeeds(String... arguments) {
        return run(false, arguments);
    }

    /** Runs a build that must fail. */
    BuildResult fails(String... arguments) {
        return run(true, arguments);
    }

    private BuildResult run(boolean fails, String... arguments) {
        List<String> all = Stream.concat(Stream.of(arguments), Stream.of("--console=plain", "--no-watch-fs")).toList();
        GradleRunner runner = GradleRunner.create().withProjectDir(project.toFile()).withTestKitDir(USER_HOME.toFile()).withPluginClasspath().withArguments(all);
        ThrowingSupplier<BuildResult> run = fails ? runner::buildAndFail : runner::build;
        return assertTimeoutPreemptively(DEADLINE, run, "the build " + all + " did not finish");
    }

    /** The outcome of a task of the build; a task the build did not run fails here, named, with the build's output. */
    static TaskOutcome outcome(BuildResult result, String task) {
        return Objects.requireNonNull(result.task(task), () -> task + " did not run: " + result.getOutput()).getOutcome();
    }
}
