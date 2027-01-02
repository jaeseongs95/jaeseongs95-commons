// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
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
        static void main(String[] args) throws IOException, InterruptedException {
            // The standard streams as the command of the child sets them: that they write UTF-8 is what the test reads.
            PrintStream out = System.out;
            PrintStream err = System.err;
            out.println("args=" + String.join("|", args));
            out.println("pid=" + ProcessHandle.current().pid());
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
            if (args.length > 0 && "read".equals(args[0])) {
                out.println("read=" + System.in.readAllBytes().length);
                out.flush();
            }
            if (args.length > 0 && "sleep".equals(args[0])) {
                Thread.sleep(Duration.ofMinutes(5));
            }
            System.exit(args.length > 0 && args[0].startsWith("exit") ? Integer.parseInt(args[0].substring(4)) : 0);
        }
    }

    /** Runs the probe as a child of its own, so that the probe inherits what this process was given. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Relay {
        static void main() throws IOException, InterruptedException {
            PrintStream out = System.out;
            out.print(ChildJvm.running(Probe.class, PREFIX).run().output());
            out.flush();
        }
    }

    @TempDir
    Path work;

    // TODO-CASE An option variable of the Java launcher that the parent has does not reach the child unless it is set for it.
    @Test
    void anInheritedOptionVariableDoesNotReachTheChild() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Relay.class).environment("JAVA_TOOL_OPTIONS", "-Dcommons.test.inherited=true").run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("tool=null"), result.output());
    }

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

    /** The child sleeps far longer than the time it is given, which is ample for a JVM to start and print. */
    @Test
    @VeridgerCase("CF-TC-INT-0102")
    void aChildThatDoesNotEndInTimeIsKilledAndTheFailureShowsWhatItPrinted() {
        ChildJvm.Builder child = ChildJvm.running(Probe.class, PREFIX).arguments("sleep").timeout(Duration.ofSeconds(30));

        AssertionError failure = assertThrows(AssertionError.class, child::run);

        assertTrue(failure.getMessage().contains("did not end"), failure.getMessage());
        assertTrue(failure.getMessage().contains("args=sleep"), failure.getMessage());
        assertTrue(failure.getMessage().contains("on-stderr"), failure.getMessage());
        long pid = Long.parseLong(failure.getMessage().lines().filter(line -> line.startsWith("pid=")).findFirst().orElseThrow().substring("pid=".length()));
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "the child is killed");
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

    // TODO-CASE An argument of an argument file keeps its backslashes, double quotes and line breaks.
    @Test
    void anArgumentOfAnArgumentFileIsEscaped() throws IOException {
        List<String> command = ChildJvm.running(Probe.class).jvmOptions("-Da=C:\\a b", "-Db=say \"hi\"\r\nbye").argumentFileIn(work).command();

        List<String> lines = Files.readAllLines(Path.of(command.get(1).substring(1)), Charset.forName(System.getProperty("native.encoding")));
        assertTrue(lines.contains("\"-Da=C:\\\\a b\""), lines.toString());
        assertTrue(lines.contains("\"-Db=say \\\"hi\\\"\\r\\nbye\""), lines.toString());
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
        AtomicReference<@Nullable Throwable> ended = new AtomicReference<>();
        AtomicReference<@Nullable ProcessHandle> known = new AtomicReference<>();
        AtomicReference<@Nullable Boolean> aliveWhenTheRunEnded = new AtomicReference<>();
        Thread runner = Thread.ofPlatform().start(() -> {
            try {
                ChildJvm.running(Staying.class).arguments(pidFile.toString()).run();
            } catch (Exception failure) {
                ProcessHandle started = known.get();
                aliveWhenTheRunEnded.set(started != null && started.isAlive());
                ended.set(failure);
            }
        });
        ProcessHandle child = ProcessHandle.of(Long.parseLong(Awaiting.textOf(pidFile, Duration.ofMinutes(1)))).orElseThrow();
        known.set(child);
        try {
            runner.interrupt();
            runner.join(Duration.ofMinutes(1));

            assertInstanceOf(InterruptedException.class, ended.get());
            assertEquals(Boolean.FALSE, aliveWhenTheRunEnded.get(), "the child is gone before the run fails, so its output files are free");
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

    // TODO-CASE The input reaches the child whole and is followed by its end.
    @Test
    void theInputIsGivenToTheChild() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).arguments("read").input(new byte[1 << 20]).run();

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("read=" + (1 << 20)), result.output());
        assertFalse(result.inputNotTaken());
    }

    // TODO-CASE A child that is run without input sees the end of its input at once.
    @Test
    void aChildWithoutInputSeesItsEnd() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).arguments("read").run();

        assertTrue(result.output().contains("read=0"), result.output());
        assertFalse(result.inputNotTaken());
    }

    // TODO-CASE A child that ends well without taking its input fails the run.
    @Test
    void aChildThatEndsWellWithoutTakingItsInputFails() {
        ChildJvm.Builder child = ChildJvm.running(Probe.class, PREFIX).arguments("exit0").input(new byte[8 << 20]);

        IOException failure = assertThrows(IOException.class, child::run);

        assertTrue(failure.getMessage().contains("without taking its input"), failure.getMessage());
    }

    // TODO-CASE A child that fails may leave its input unread, and the result says so.
    @Test
    void aChildThatFailsWithoutTakingItsInputSaysSo() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).arguments("exit3").input(new byte[8 << 20]).run();

        assertEquals(3, result.exitCode(), result.output());
        assertTrue(result.inputNotTaken());
    }

    // TODO-CASE The standard error is kept apart from the standard output when that is asked for.
    @Test
    void theStandardErrorCanBeKeptApart() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).separateError().run();

        assertTrue(result.output().contains("args="), result.output());
        assertFalse(result.output().contains("on-stderr"), result.output());
        assertTrue(result.error().contains("on-stderr"), result.error());
        assertFalse(result.error().contains("args="), result.error());
    }

    // TODO-CASE Inherited variables are removed by a condition on their names, and a variable that is set stays.
    @Test
    void variablesAreRemovedByAConditionOnTheirNames() throws Exception {
        ChildJvm.Result result = ChildJvm.running(Probe.class, PREFIX).environment("COMMONS_CHILD_JVM_TEST", "kept")
                .removeEnvironmentMatching(name -> name.toUpperCase(Locale.ROOT).startsWith("PA") || name.startsWith("COMMONS_")).run();

        assertTrue(result.output().contains("path=null"), result.output());
        assertTrue(result.output().contains("env=kept"), result.output());
    }

    /** Starts a child that stays and ends when that one has said who it is. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class LeavesOneRunning {
        static void main(String[] args) throws IOException, InterruptedException {
            new ProcessBuilder(ChildJvm.running(Staying.class).arguments(args[0]).command())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Awaiting.textOf(Path.of(args[0]), Duration.ofMinutes(1));
        }
    }

    // TODO-CASE What a child that ended by itself has started is left running.
    @Test
    void whatASuccessfulChildStartedStaysRunning() throws Exception {
        Path pidFile = work.resolve("pid");
        try (ChildProcesses left = new ChildProcesses(Duration.ofMinutes(1))) {
            ChildJvm.Result result = ChildJvm.running(LeavesOneRunning.class).arguments(pidFile.toString()).run();

            assertEquals(0, result.exitCode(), result.output());
            ProcessHandle resident = ProcessHandle.of(Long.parseLong(Files.readString(pidFile))).orElseThrow();
            left.track(resident);
            assertTrue(resident.isAlive());
        }
    }

    // TODO-CASE An argument file that cannot be written leaves no file in the folder of the test.
    @Test
    void anArgumentFileThatCannotBeWrittenLeavesNothing() throws Exception {
        // half a surrogate pair: no character set can encode it
        ChildJvm.Builder child = ChildJvm.running(Probe.class, PREFIX).jvmOptions("-Dcommons.test.option=\uD800").argumentFileIn(work);

        assertThrows(UncheckedIOException.class, child::start);

        try (var files = Files.list(work)) {
            assertEquals(List.of(), files.toList());
        }
    }

    /** Starts a child whose own argument file cannot be written: 0 when the start says so. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class UnwritableArguments {
        static void main() throws IOException {
            ChildJvm.Builder child = ChildJvm.running(WaitingJvm.class).classpath("x".repeat(10_000)).jvmOptions("-Dcommons.test.option=\uD800");
            try {
                child.start().destroyForcibly();
                System.exit(2);
            } catch (UncheckedIOException expected) {
                System.exit(0);
            }
        }
    }

    // TODO-CASE The temporary folder made for an argument file is removed when the file cannot be written.
    @Test
    void theOwnFolderOfAnArgumentFileThatCannotBeWrittenIsRemoved() throws Exception {
        ChildJvm.Result result = ChildJvm.running(UnwritableArguments.class).jvmOptions("-Djava.io.tmpdir=" + work).run();

        assertEquals(0, result.exitCode(), result.output());
        try (var files = Files.list(work)) {
            assertEquals(List.of(), files.filter(file -> file.getFileName().toString().startsWith("child-jvm-args-")).toList());
        }
    }
}
