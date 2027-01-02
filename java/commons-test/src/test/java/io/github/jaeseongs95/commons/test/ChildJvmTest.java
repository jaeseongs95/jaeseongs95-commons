// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("INT")
class ChildJvmTest {
    private static final String PREFIX = "commons.test";

    /** The child: prints what it was given and what it is, then ends as it is told. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Probe {
        static void main(String[] args) throws InterruptedException {
            // The standard streams as the command of the child sets them: that they write UTF-8 is what the test reads.
            PrintStream out = System.out;
            PrintStream err = System.err;
            out.println("args=" + String.join("|", args));
            out.println("heap=" + Runtime.getRuntime().maxMemory());
            out.println("dir=" + Path.of("").toAbsolutePath());
            out.println("env=" + System.getenv("COMMONS_CHILD_JVM_TEST"));
            out.println("unicode=가é");
            out.println("path=" + System.getenv("PATH"));
            out.println("tool=" + System.getenv("JAVA_TOOL_OPTIONS"));
            out.println("option=" + System.getProperty("commons.test.option"));
            out.flush();
            err.println("on-stderr");
            err.flush();
            if (args.length > 0 && "sleep".equals(args[0])) {
                Thread.sleep(Duration.ofMinutes(5));
            }
            System.exit(args.length > 0 && args[0].startsWith("exit") ? Integer.parseInt(args[0].substring(4)) : 0);
        }
    }

    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-INT-0097")
    void aChildRunsOnTheTestsClassPathAndItsOutputIsReadAsUtf8() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).arguments("one", "two words").run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("args=one|two words"), result.output());
        assertTrue(result.output().contains("unicode=가é"), result.output());
        assertTrue(result.output().contains("on-stderr"), "standard error is merged: " + result.output());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0098")
    void theExitCodeIsTheChildsOwn() throws Exception {
        assertEquals(7, ChildJvm.running(Probe.class, PREFIX).arguments("exit7").run().exitCode());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0099")
    void theHeapIsTheOneAskedFor() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).heap("48m").run();
        long heap = Long.parseLong(result.output().lines().filter(line -> line.startsWith("heap=")).findFirst().orElseThrow().substring("heap=".length()));
        assertTrue(heap <= 48L * 1024 * 1024 && heap > 8L * 1024 * 1024, "max heap of the child: " + heap);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0100")
    void aHeapThatIsNotSetAddsNoOption() {
        List<String> command = ChildJvm.running(Probe.class, PREFIX).heap(null).command();
        assertFalse(command.stream().anyMatch(part -> part.startsWith("-Xmx")), command.toString());
        assertFalse(command.stream().anyMatch(part -> part.contains("null")), command.toString());
        assertEquals(ChildJvm.javaProgram().toString(), command.getFirst());
        assertEquals(Probe.class.getName(), command.getLast());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0101")
    void theWorkingFolderAndTheEnvironmentAreTheOnesGiven() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).workingDirectory(work).environment("COMMONS_CHILD_JVM_TEST", "set-by-test").run();
        assertTrue(result.output().contains("dir=" + work.toRealPath()) || result.output().contains("dir=" + work), result.output());
        assertTrue(result.output().contains("env=set-by-test"), result.output());
    }

    /** The child says on its standard error that it has printed; then no time is left for it. */
    @Test
    @VeridgerCase("CF-TC-INT-0102")
    void aChildThatDoesNotEndInTimeIsKilledAndTheFailureShowsWhatItPrinted() throws Exception {
        Path output = work.resolve("child.out");
        Process child = new ProcessBuilder(ChildJvm.running(Probe.class, PREFIX).arguments("sleep").command()).redirectOutput(output.toFile()).start();
        try (BufferedReader said = child.errorReader(StandardCharsets.UTF_8)) {
            assertEquals("on-stderr", said.readLine());
            AssertionError failure = assertThrows(AssertionError.class, () -> ChildJvm.Builder.ended(child, output, Duration.ZERO));
            assertTrue(failure.getMessage().contains("did not end"), failure.getMessage());
            assertTrue(failure.getMessage().contains("args=sleep"), failure.getMessage());
            assertFalse(child.isAlive(), "the child is killed");
        } finally {
            child.destroyForcibly();
        }
    }

    /** Writes its process id to the file it is given and stays. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Staying {
        static void main(String[] args) throws IOException, InterruptedException {
            Path file = Path.of(args[0]);
            Path draft = file.resolveSibling(file.getFileName() + ".draft");
            Files.writeString(draft, Long.toString(ProcessHandle.current().pid()));
            Files.move(draft, file);
            Thread.sleep(Duration.ofMinutes(5));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0007")
    void aClassPathLongerThanACommandLineStillStartsTheChild() throws Exception {
        StringBuilder classpath = new StringBuilder(System.getProperty("java.class.path"));
        while (classpath.length() < 40_000) {
            classpath.append(File.pathSeparator).append(work.resolve("no-such-entry-" + classpath.length()));
        }

        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).classpath(classpath.toString()).arguments("one").run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("args=one"), result.output());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0008")
    void anArgumentFileCarriesTheOptionsWithSpacesAndQuotes() throws Exception {
        ChildJvm.Builder child = ChildJvm.running(Probe.class, PREFIX).argumentFileIn(work).jvmOptions("-Dcommons.test.option=a b \\ \"c\"");

        ChildJvm.Result result = child.run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("option=a b \\ \"c\""), result.output());
        try (var files = Files.list(work)) {
            assertTrue(files.anyMatch(file -> file.getFileName().toString().endsWith(".args")));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0009")
    void removedVariablesDoNotReachTheChildWhateverTheirCase() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).removeEnvironment("pAtH").run();

        assertTrue(result.output().contains("path=null"), result.output());
        assertTrue(result.output().contains("tool=null"), result.output());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0010")
    void anInterruptedRunKillsTheChild() throws Exception {
        Path pidFile = work.resolve("pid");
        AtomicReference<Throwable> ended = new AtomicReference<>();
        Thread runner = Thread.ofPlatform().start(() -> {
            try {
                ChildJvm.running(Staying.class).arguments(pidFile.toString()).run();
            } catch (Exception failure) {
                ended.set(failure);
            }
        });
        ProcessHandle child = ProcessHandle.of(Long.parseLong(Awaiting.textOf(pidFile, Duration.ofMinutes(1)))).orElseThrow();
        try {
            runner.interrupt();
            runner.join(Duration.ofMinutes(1));

            assertInstanceOf(InterruptedException.class, ended.get());
            assertTrue(Awaiting.within(() -> !child.isAlive(), Duration.ofMinutes(1)), "the child is killed");
        } finally {
            child.destroyForcibly();
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0011")
    void theCoverageAgentPathsAreAbsolute() {
        String option = ChildJvm.absoluteAgentPaths("-javaagent:lib/jacocoagent.jar=destfile=build/jacoco.exec,append=true");

        assertEquals("-javaagent:" + Path.of("lib/jacocoagent.jar").toAbsolutePath() + "=destfile=" + Path.of("build/jacoco.exec").toAbsolutePath() + ",append=true", option);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0103")
    void aStartedChildCanBeWaitedForByTheCaller() throws Exception {
        Process process = ChildJvm.running(Probe.class, PREFIX).arguments("exit3").start();
        assertTrue(process.waitFor(java.util.concurrent.TimeUnit.MINUTES.toSeconds(2), java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(3, process.exitValue());
    }
}
