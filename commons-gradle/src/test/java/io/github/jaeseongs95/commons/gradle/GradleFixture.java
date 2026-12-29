// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.function.ThrowingSupplier;

/**
 * A Gradle build in a folder of a test, run with Gradle TestKit (<a href="https://docs.gradle.org/current/userguide/test_kit.html">user guide</a>). The plugins of this module are on its plugin
 * class path, and it has the version catalog of this repository, copied.
 *
 * <p>When the test task names a JaCoCo agent (the system properties {@code commons.testkit.agent} and {@code commons.testkit.executionData}), the daemon of a build gets it too, so that what the
 * plugins run there is measured. Two things make that data usable:
 * <ul>
 * <li>Gradle rewrites the classes of an injected plugin class path while its own instrumentation agent is on, and JaCoCo matches data to classes by a checksum of their bytes
 * (<a href="https://www.jacoco.org/jacoco/trunk/doc/classids.html">class ids</a>). With that agent off ({@code org.gradle.internal.instrumentation.agent=false}) and another agent attached,
 * a build without the configuration cache loads the class files as they are.</li>
 * <li>A daemon ends after the tests do, so it does not write at its exit: an init script writes the data at the end of each build.</li>
 * </ul>
 * A build with the configuration cache or with isolated projects gets no agent: there Gradle supports another agent only with its own, which rewrites the classes.
 */
final class GradleFixture {
    /** The deadline of a build: a build that is not finished by then is stuck. The first build of a checkout takes the time its downloads take. */
    private static final Duration DEADLINE = Duration.ofMinutes(15);

    /** The catalog of this repository; a test runs in the folder of its module. */
    private static final Path CATALOG = Path.of("..", "gradle", "libs.versions.toml");

    /** The Gradle user home of these builds. It outlives a test run, so what one of them downloaded is there for the next. */
    private static final Path USER_HOME = Path.of("build", "test-kit").toAbsolutePath();

    /** The jar of the JaCoCo agent and the file its data goes to; null when the tests are run without them (from an IDE). */
    private static final String AGENT = System.getProperty("commons.testkit.agent");
    private static final String EXECUTION_DATA = System.getProperty("commons.testkit.executionData");

    /** The heap and metaspace Gradle gives a daemon when a build states none: <a href="https://docs.gradle.org/current/userguide/build_environment.html">build environment</a>. */
    private static final String DEFAULT_DAEMON_JVM = "-Xmx512m -XX:MaxMetaspaceSize=384m";

    /** Writes the data the agent holds at the end of the build, from inside the daemon (<a href="https://www.jacoco.org/jacoco/trunk/doc/api/org/jacoco/agent/rt/IAgent.html">IAgent</a>). */
    private static final String DUMP_SCRIPT = """
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters

            abstract class CoverageDump implements BuildService<BuildServiceParameters.None>, AutoCloseable {
                @Override
                void close() {
                    def loader = ClassLoader.systemClassLoader
                    def agent = Class.forName('org.jacoco.agent.rt.RT', true, loader).getMethod('getAgent').invoke(null)
                    Class.forName('org.jacoco.agent.rt.IAgent', true, loader).getMethod('dump', boolean).invoke(agent, true)
                }
            }

            if (gradle.parent == null) {
                gradle.sharedServices.registerIfAbsent('testKitCoverageDump', CoverageDump) {}.get()
            }
            """;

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
        List<String> all = Stream.concat(Stream.concat(Stream.of(arguments), Stream.of("--console=plain", "--no-watch-fs")), coverage(arguments).stream()).toList();
        GradleRunner runner = GradleRunner.create().withProjectDir(project.toFile()).withTestKitDir(USER_HOME.toFile()).withPluginClasspath().withArguments(all);
        ThrowingSupplier<BuildResult> run = fails ? runner::buildAndFail : runner::build;
        return assertTimeoutPreemptively(DEADLINE, run, "the build " + all + " did not finish");
    }

    /** The arguments that measure the coverage of the plugins in the daemon of this build; none when there is no agent or the build cannot have one. */
    private List<String> coverage(String... arguments) {
        boolean instrumented = Stream.of(arguments).anyMatch(argument -> argument.equals("--configuration-cache") || argument.equals("-Dorg.gradle.isolated-projects=true"));
        if (AGENT == null || EXECUTION_DATA == null || instrumented) {
            return List.of();
        }
        try {
            Properties properties = new Properties();
            Path stated = project.resolve("gradle.properties");
            if (Files.exists(stated)) {
                try (Reader reader = Files.newBufferedReader(stated)) {
                    properties.load(reader);
                }
            }
            write("coverage.init.gradle", DUMP_SCRIPT);
            String agent = "\"-javaagent:" + AGENT + "=destfile=" + EXECUTION_DATA + ",append=true,dumponexit=false,includes=io.github.jaeseongs95.commons.*\"";
            return List.of("-Dorg.gradle.internal.instrumentation.agent=false", "-Dorg.gradle.jvmargs=" + properties.getProperty("org.gradle.jvmargs", DEFAULT_DAEMON_JVM) + " " + agent,
                    "--init-script", project.resolve("coverage.init.gradle").toString());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** The outcome of a task of the build; a task the build did not run fails here, named, with the build's output. */
    static TaskOutcome outcome(BuildResult result, String task) {
        return Objects.requireNonNull(result.task(task), () -> task + " did not run: " + result.getOutput()).getOutcome();
    }
}
