// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The heap ledger in a real Gradle build (<a href="https://docs.gradle.org/current/userguide/test_kit.html">Gradle TestKit</a>). The build is a small one of its own, three modules with one JUnit test
 * each, that applies the plugins of this module ({@link GradleFixture}): the root project and each module state what their largest task claims and reserve the heap of their tasks
 * ({@code HeapLedgerPlugin}), and the settings refuse a module without it ({@code HeapLedgerGuardPlugin}). The sizes the ledger counts are given as the properties a build of the repository takes. Every case is judged by what the build does: its
 * outcome, the outcome of its tasks and the output of the ledger and of the processes the tasks start.
 *
 * <p>The first case is the settings with which the build once stopped: the ledger on, -Pcommons.build.heapLimitMiB=2048 and --max-workers=2, and the Test tasks finish although
 * their reservations together are over the limit; the judgment is that the build finishes, with every task successful and every Test task having reserved, and it runs with the
 * configuration cache. No wait of a length is part of it. A build that does not finish ends in two ways: the ledger's own
 * wait, which ends a task that waits for the heap for longer than {@code commons.heap.maxWaitMinutes} (one minute here) with a failure, and the deadline of the test, which ends a build that is
 * stuck elsewhere.
 *
 * <pre>
 * Case                         Input                                                       Expected
 * three Test tasks, 2 workers  limit 2048 MiB, daemon 512 MiB, a Test task reserves 1024    the build ends successfully; :a:test, :b:test and :c:test are SUCCESS and each reserved 1024 MiB
 * ledger off                   no commons.heap.ledger, and commons.heap.ledger=false with a limit  the build succeeds and the ledger says nothing and writes nothing
 * ledger on without a limit    commons.heap.ledger=true, no commons.build.heapLimitMiB             the build fails and names the property that is missing (no default limit)
 * limit above 2048             limit 4096 MiB, a Test task of 2 GiB (2816 MiB claimed)     the build's maximum claim is over 2048 MiB (no upper bound on the limit)
 * module without the plugin    ledger on, a Test task of a module that does not apply the plugin  the build fails and names the task and the plugin
 * JavaExec and Exec tasks      ledger on, a JavaExec task and an Exec task                 each reserves 512 MiB; the JavaExec JVM gets -Xmx512m, the Exec JVM reads -Xmx512m from JAVA_TOOL_OPTIONS
 * </pre>
 */
@VeridgerKind("CLI")
class HeapLedgerBuildTest {
    private static final List<String> MODULES = List.of("a", "b", "c");
    private static final Pattern MAXIMUM_CLAIM = Pattern.compile("Heap ledger: build daemon \\d+ MiB, maximum claim (\\d+) MiB");

    /** Isolated fixture build created fresh for each test method so tests never share mutable Gradle state. */
    @TempDir
    Path project;

    private GradleFixture fixture;

    @BeforeEach
    void writeTheBuild() throws IOException {
        fixture = new GradleFixture(project);
        writeBuild();
    }

    @TempDir
    Path ledgerFolder;

    @Test
    @VeridgerCase("CF-TC-CLI-0047")
    void threeTestTasksOverTheLimitTogetherFinishWithTwoWorkers() {

        BuildResult result = build(false, ":a:test", ":b:test", ":c:test", "--max-workers=2", "--configuration-cache", "-Pcommons.heap.ledger=true", "-Pcommons.build.heapLimitMiB=2048");

        for (String module : MODULES) {
            String task = ":" + module + ":test";
            assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, task), task);
            assertTrue(result.getOutput().contains("Heap ledger: " + task + " reserves 1024 MiB"), task + " reserved no heap, so the ledger was not on: " + result.getOutput());
        }
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0048")
    void theLedgerIsOffUnlessItsPropertyIsTrue() throws IOException {

        BuildResult withoutProperty = build(false, "help");
        BuildResult stated = build(false, "help", "-Pcommons.heap.ledger=false", "-Pcommons.build.heapLimitMiB=2048");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(withoutProperty, ":help"));
        assertFalse(withoutProperty.getOutput().contains("Heap ledger:"), "the ledger is on although commons.heap.ledger is not stated: " + withoutProperty.getOutput());
        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(stated, ":help"));
        assertFalse(stated.getOutput().contains("Heap ledger:"), "the ledger is on although commons.heap.ledger=false: " + stated.getOutput());
        assertEquals(List.of(), listFiles(ledgerFolder), "the ledger wrote into its folder although it is off");
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0049")
    void theLedgerOnRequiresItsLimitAndHasNoDefault() {

        BuildResult result = build(true, "help", "-Pcommons.heap.ledger=true");

        assertTrue(result.getOutput().contains("commons.build.heapLimitMiB"), "the failure does not name the property that states the limit: " + result.getOutput());
        assertFalse(result.getOutput().contains("Heap ledger:"), "the ledger ran without a limit: " + result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0050")
    void theLimitHasNoUpperBound() {
        // A Test task with a 2 GiB heap claims 2048 + 768 MiB (its child JVMs); the build's maximum claim is its daemon and that, held to the limit and to nothing else.
        BuildResult result = build(false, ":a:test", "-Pcommons.test.heap=2g", "-Pcommons.heap.ledger=true", "-Pcommons.build.heapLimitMiB=4096");

        Matcher claim = MAXIMUM_CLAIM.matcher(result.getOutput());
        assertTrue(claim.find(), "the ledger did not report the build's claim: " + result.getOutput());
        long maximumClaim = Long.parseLong(claim.group(1));
        assertTrue(maximumClaim > 2048L && maximumClaim <= 4096L, "the maximum claim " + maximumClaim + " MiB is not held to the limit of 4096 MiB alone");
    }

    /** Nothing would reserve the heap of such a task, so the build is refused before a task runs. */
    @Test
    @VeridgerCase("CF-TC-CLI-0051")
    void aModuleThatStartsAJvmWithoutTheLedgersPluginIsRefused() {

        BuildResult result = build(true, ":without:test", "-Pcommons.heap.ledger=true", "-Pcommons.build.heapLimitMiB=2048");

        assertTrue(result.getOutput().contains(":without:test starts a JVM, but its project does not apply the plugin io.github.jaeseongs95.commons.heap-ledger"), result.getOutput());
        assertEquals(List.of(), result.getTasks().stream().filter(task -> task.getPath().startsWith(":without:")).toList());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0052")
    void javaExecAndExecTasksReserveToo() {

        BuildResult result = build(false, ":a:hello", ":a:javaVersion", "--max-workers=2", "-Pcommons.heap.ledger=true", "-Pcommons.build.heapLimitMiB=2048");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, ":a:hello"));
        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, ":a:javaVersion"));
        String output = result.getOutput();
        assertTrue(output.contains("Heap ledger: :a:hello reserves 512 MiB"), ":a:hello (JavaExec) did not reserve its heap: " + output);
        assertTrue(output.contains("Heap ledger: :a:javaVersion reserves 512 MiB"), ":a:javaVersion (Exec) did not reserve its heap: " + output);
        assertTrue(output.lines().anyMatch(line -> line.startsWith("hello jvm arguments") && line.contains("-Xmx512m")), "the JavaExec JVM was given no -Xmx512m: " + output);
        assertTrue(output.lines().anyMatch(line -> line.contains("Picked up JAVA_TOOL_OPTIONS:") && line.contains("-Xmx512m")), "the Exec JVM did not read -Xmx512m from JAVA_TOOL_OPTIONS: " + output);
    }

    /**
     * The fixture build: three modules with one JUnit test each, and a fourth that does not apply the ledger's plugin. A test JVM has 256 MiB unless a case states another heap; its child JVMs are
     * counted at the larger of two sums (2 x 256 and 256 + 512 MiB), 768 MiB, so a Test task reserves 1024 MiB, and two of them with the daemon (512 + 2048) are over 2048 MiB.
     * Module a has a JavaExec task (hello) and an Exec task (javaVersion), which start a JVM each when a case runs them.
     */
    private void writeBuild() throws IOException {
        fixture.write("settings.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.heap-ledger-guard")
                }
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "heap-ledger-fixture"
                include("a", "b", "c", "without")
                """);
        // The daemon's heap is stated, so that the ledger counts a known 512 MiB for it; the modules run side by side. The heaps are those a computer states, and the floor is that of
        // a product whose tests start JVMs of its own (256 MiB and 512 MiB at once).
        fixture.write("gradle.properties", """
                org.gradle.jvmargs=-Xmx512m
                org.gradle.parallel=true
                commons.test.heap=256m
                commons.test.childHeap=256m
                commons.heap.childrenFloorMiB=768
                """);
        fixture.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.heap-ledger")
                    id("io.github.jaeseongs95.commons.requested-poms")
                }
                """);
        String module = """
                plugins {
                    java
                    LEDGER
                }
                dependencies {
                    testImplementation(platform(libs.spring.boot.bom))
                    testImplementation("org.junit.jupiter:junit-jupiter")
                    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
                }
                tasks.test {
                    useJUnitPlatform()
                    maxHeapSize = providers.gradleProperty("commons.test.heap").get()
                }
                """;
        String ledger = module.replace("LEDGER", "id(\"io.github.jaeseongs95.commons.heap-ledger\")");
        String jvmTasks = """
                tasks.register<JavaExec>("hello") {
                    classpath = sourceSets.main.get().runtimeClasspath
                    mainClass = "Hello"
                }
                tasks.register<Exec>("javaVersion") {
                    commandLine("JAVA_PROGRAM", "-version")
                }
                """.replace("JAVA_PROGRAM", javaProgram().toString().replace("\\", "\\\\").replace("$", "\\$"));
        fixture.write("a/build.gradle.kts", ledger + jvmTasks);
        fixture.write("b/build.gradle.kts", ledger);
        fixture.write("c/build.gradle.kts", ledger);
        fixture.write("without/build.gradle.kts", module.replace("LEDGER", ""));
        for (String name : List.of("a", "b", "c", "without")) {
            fixture.write(name + "/src/test/java/HeldTest.java", """
                    import org.junit.jupiter.api.Test;

                    class HeldTest {
                        @Test
                        void runs() {
                        }
                    }
                    """);
        }
        fixture.write("a/src/main/java/Hello.java", """
                public class Hello {
                    public static void main(String[] arguments) {
                        System.out.println("hello jvm arguments " + java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());
                    }
                }
                """);
    }

    /** The {@code java} program of this JVM as the JDK reports it; {@code java.home} with {@code bin/java} only where it reports none. */
    private static Path javaProgram() {
        return ProcessHandle.current().info().command().map(Path::of).orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java"));
    }

    /** Runs the fixture build; it must succeed, or, with {@code fails}, it must fail. The ledger's folder and a wait of one minute at most are stated for every run. */
    private BuildResult build(boolean fails, String... arguments) {
        String[] all = Stream.concat(Stream.of(arguments), Stream.of("-Pcommons.heap.maxWaitMinutes=1", "-Pcommons.heap.ledgerDir=" + ledgerFolder)).toArray(String[]::new);
        return fails ? fixture.fails(all) : fixture.succeeds(all);
    }

    private static List<String> listFiles(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }
}
