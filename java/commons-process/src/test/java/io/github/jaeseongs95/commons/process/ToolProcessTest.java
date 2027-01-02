// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static io.github.jaeseongs95.commons.process.Nulls.nullValue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opentest4j.AssertionFailedError;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link ToolProcess#run} with real child JVMs ({@link ToolProcessProbe}); nothing here needs a shell or an OS tool. */
@VeridgerKind("UNIT")
class ToolProcessTest {
    private static final Duration LONG = Duration.ofMinutes(2);
    private static final Duration GRACE = Duration.ZERO;
    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final int MIB = 1024 * 1024;

    @TempDir
    Path temporary;

    private static List<String> probe(String... arguments) {
        return ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments(arguments).command();
    }

    /** The output and error output kept in memory, up to 16 MiB. */
    private static ToolProcess.Command command(Duration timeout, String... arguments) {
        return ToolProcess.Command.of(probe(arguments), timeout, GRACE, WAIT)
                .withOutput(ToolProcess.Capture.bytes(16 * MIB, ToolProcess.Overflow.FAIL), ToolProcess.Capture.bytes(16 * MIB, ToolProcess.Overflow.KEEP_HEAD));
    }

    private static ToolProcess.Command command(String... arguments) {
        return command(LONG, arguments);
    }

    private static String text(ToolProcess.Captured captured) {
        return new String(captured.bytes(), StandardCharsets.UTF_8);
    }

    private static void assertExit(int code, ToolProcess.Result result) {
        assertFalse(result.timedOut(), "the tool did not finish within its deadline");
        assertFalse(result.overflowed(), "the tool wrote more than its limit");
        assertEquals(OptionalInt.of(code), result.exitCode(), () -> text(result.stderr()));
    }

    private static long pid(Path file) throws InterruptedException {
        return Long.parseLong(Awaiting.textOf(file, LONG));
    }

    private static void assertDead(long pid) throws InterruptedException, ExecutionException, TimeoutException {
        var handle = ProcessHandle.of(pid);
        if (handle.isPresent()) {
            handle.get().onExit().get(10, TimeUnit.SECONDS);
        }
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "process " + pid + " is still alive");
    }

    private static void end(Path pidFile) throws IOException {
        if (Files.exists(pidFile)) {
            ProcessHandle.of(Long.parseLong(Files.readString(pidFile).trim())).ifPresent(handle -> {
                var exit = handle.onExit();
                handle.destroyForcibly();
                exit.orTimeout(30, TimeUnit.SECONDS).join();
            });
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0907")
    void arrayRecordsCompareContentsAndDoNotPrintBytes() {
        byte[] first = "private-output".getBytes(StandardCharsets.UTF_8);
        byte[] same = first.clone();
        byte[] different = "different".getBytes(StandardCharsets.UTF_8);
        var base = ToolProcess.Command.of(List.of("program"), LONG, GRACE, WAIT);
        var command = base.withStdin(ToolProcess.Stdin.bytes(first));
        var input = (ToolProcess.Stdin.Bytes) command.stdin();
        assertEquals(input, ToolProcess.Stdin.bytes(same));
        assertEquals(input.hashCode(), ToolProcess.Stdin.bytes(same).hashCode());
        assertNotEquals(input, ToolProcess.Stdin.bytes(different));
        assertNotEquals(input, ToolProcess.Stdin.none());
        assertFalse(command.toString().contains("private-output"));
        assertFalse(command.toString().contains(java.util.Arrays.toString(first)));

        var captured = new ToolProcess.Captured(first, false);
        assertEquals(captured, new ToolProcess.Captured(same, false));
        assertEquals(captured.hashCode(), new ToolProcess.Captured(same, false).hashCode());
        assertNotEquals(captured, new ToolProcess.Captured(different, false));
        assertNotEquals(captured, new ToolProcess.Captured(same, true));
        assertThrows(NullPointerException.class, () -> new ToolProcess.Captured(nullValue(), false));
        assertFalse(captured.toString().contains("private-output"));
        assertFalse(captured.toString().contains(java.util.Arrays.toString(first)));

        // Defensive byte[] copy on construction and accessors
        first[0] = 'X';
        assertArrayEquals(same, input.content());
        assertArrayEquals(same, captured.bytes());
        input.content()[0] = 'Y';
        captured.bytes()[0] = 'Z';
        assertArrayEquals(same, input.content());
        assertArrayEquals(same, captured.bytes());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0908")
    void aCommandRefusesWhatItCannotRun() {
        Duration second = Duration.ofSeconds(1);
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of(), second, GRACE, WAIT));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of("cmd"), Duration.ZERO, GRACE, WAIT));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of("cmd"), Duration.ofMillis(-1), GRACE, WAIT));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of("cmd"), second, Duration.ofMillis(-1), WAIT));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of("cmd"), second, GRACE, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Capture.bytes(-1, ToolProcess.Overflow.FAIL));
        assertThrows(NullPointerException.class, () -> ToolProcess.Capture.bytes(1, nullValue()));
        assertThrows(NullPointerException.class, () -> ToolProcess.Command.of(nullValue(), second, GRACE, WAIT));
        assertThrows(NullPointerException.class, () -> ToolProcess.Command.of(List.of("cmd"), nullValue(), GRACE, WAIT));
        var command = ToolProcess.Command.of(List.of("cmd"), second, GRACE, WAIT);
        assertThrows(IllegalArgumentException.class, () -> command.withOutput(ToolProcess.Capture.mergedIntoStdout(), ToolProcess.Capture.discard()));
        Path file = temporary.resolve("both");
        assertThrows(IllegalArgumentException.class, () -> command.withOutput(ToolProcess.Capture.file(file), ToolProcess.Capture.file(file)));
        Map<String, String> nullKey = new java.util.HashMap<>();
        nullKey.put(nullValue(), "v");
        assertThrows(NullPointerException.class, () -> ToolProcess.Environment.inherited().setting(nullKey));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0909")
    void aProgramThatCannotStartIsAFailureThatSaysItDidNot() {
        var missing = ToolProcess.Command.of(List.of(temporary.resolve("missing-executable").toString()), LONG, GRACE, WAIT);
        ToolProcess.RunFailure failure = assertThrows(ToolProcess.RunFailure.class, () -> ToolProcess.run(missing));
        assertFalse(failure.started());
        assertEquals("Tool could not start", failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0374")
    void anOutputThatCannotBeReadFailsTheRunAsStarted() {
        UnaryOperator<InputStream> unreadable = pipe -> new FilterInputStream(pipe) {
            @Override
            public int available() throws IOException {
                throw new IOException("the pipe cannot be read");
            }
        };
        ToolProcess.RunFailure failure = assertThrows(ToolProcess.RunFailure.class,
                () -> ToolProcess.run(command("say", "0"), Thread.ofVirtual().factory(), unreadable));
        assertTrue(failure.started());
        assertEquals("Tool I/O failed after launch", failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0910")
    void aToolThatEndsReturnsItsExitCodeAndOutput() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("say", "0"));
        assertExit(0, result);
        assertEquals("out-text", text(result.stdout()));
        assertEquals("err-text", text(result.stderr()));
        assertEquals(List.of(), result.survivors());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0911")
    void aNonZeroExitCodeIsAResultNotAnError() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("say", "7"));
        assertExit(7, result);
        assertEquals("out-text", text(result.stdout()));
    }

    /** The tool sleeps for two minutes, so it cannot end by itself; how far it had come when the time was up does not matter. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0912")
    void aToolPastItsDeadlineIsTimedOutAndKilled() throws Exception {
        Path sleeperPid = temporary.resolve("sleeper.pid");
        ToolProcess.Result result = ToolProcess.run(command(Duration.ofMillis(200), "sleep", sleeperPid.toString()));
        assertTrue(result.timedOut());
        assertEquals(OptionalInt.empty(), result.exitCode());
        assertEquals(List.of(), result.survivors());
        // The command line of a process is not told everywhere (Windows), so a tool that came far enough to write its id is also looked up by it.
        String written = Files.exists(sleeperPid) ? Files.readString(sleeperPid).strip() : "";
        if (!written.isEmpty()) {
            assertDead(Long.parseLong(written));
        }
        String marker = sleeperPid.toString();
        assertEquals(List.of(), ProcessHandle.current().children()
                        .filter(child -> child.isAlive() && child.info().commandLine().map(line -> line.contains(marker)).orElse(false))
                        .toList(), "the tool is gone");
    }

    /** The tool has started another process, as a launcher starts a server: the deadline ends both, and the run is told as timed out. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0003")
    void aToolPastItsDeadlineIsTimedOutAndKilledWithWhatItStarted() throws Exception {
        Path toolPid = temporary.resolve("tool.pid");
        Path startedPid = temporary.resolve("started.pid");
        // Long enough for both JVMs to start and write their ids, and far below the two minutes they sleep.
        var tree = command(Duration.ofSeconds(20), "tree", toolPid.toString(), startedPid.toString());
        FutureTask<ToolProcess.Result> run = new FutureTask<>(() -> ToolProcess.run(tree));
        Thread.ofVirtual().start(run);
        List<ProcessHandle> processes = new ArrayList<>();
        for (Path file : List.of(toolPid, startedPid)) {
            processes.add(ProcessHandle.of(pid(file)).orElseThrow());
        }

        assertTrue(run.get(LONG.toSeconds(), TimeUnit.SECONDS).timedOut());
        for (ProcessHandle process : processes) {
            assertDead(process.pid());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0913")
    void aLargeOutputDoesNotStopTheToolAndArrivesWhole() throws Exception {
        long size = 8L * MIB;
        ToolProcess.Result result = ToolProcess.run(command("flood", Long.toString(size)));
        assertExit(0, result);
        assertEquals(size, result.stdout().bytes().length);
        assertFalse(result.stdout().truncated());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0914")
    void aToolThatKeepsWritingPastTheLimitIsOverflowedAndKilled() throws Exception {
        Path pidFile = temporary.resolve("flooder.pid");
        ToolProcess.Result result = ToolProcess.run(command("flood-forever", pidFile.toString())
                .withOutput(ToolProcess.Capture.bytes(MIB, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard()));
        assertTrue(result.overflowed());
        assertFalse(result.timedOut());
        assertEquals(OptionalInt.empty(), result.exitCode());
        assertEquals(0, result.stdout().bytes().length);
        assertDead(pid(pidFile));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0915")
    @ValueSource(ints = {0, 10})
    void anOutputOverTheLimitWhenTheToolEndsIsOverflowedAndOneAtTheLimitIsNot(int limit) throws Exception {
        var capture = ToolProcess.Capture.bytes(limit, ToolProcess.Overflow.FAIL);
        assertTrue(ToolProcess.run(command("flood", Integer.toString(limit + 1)).withOutput(capture, ToolProcess.Capture.discard())).overflowed());
        ToolProcess.Result result = ToolProcess.run(command("flood", Integer.toString(limit)).withOutput(capture, ToolProcess.Capture.discard()));
        assertExit(0, result);
        assertEquals(limit, result.stdout().bytes().length);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0375")
    void aHeadLimitKeepsTheFirstBytesAndNeverStopsTheTool() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("flood", Long.toString(8L * MIB))
                .withOutput(ToolProcess.Capture.bytes(MIB, ToolProcess.Overflow.KEEP_HEAD), ToolProcess.Capture.discard()));
        assertExit(0, result);
        assertEquals(MIB, result.stdout().bytes().length);
        assertTrue(result.stdout().truncated());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0916")
    void theEnvironmentIsOverriddenAndANamedVariableIsRemoved() throws Exception {
        String name = "COMMONS_TOOL_PROCESS_TEST";
        var given = ToolProcess.Environment.inherited().setting(Map.of(name, "given"));
        assertEquals("given", text(ToolProcess.run(command("env", name).withEnvironment(given)).stdout()));
        assertEquals("<unset>", text(ToolProcess.run(command("env", name)).stdout()));
        // A variable this process has and the child inherits, that the JVM and the OS loader do not need: it is there, then removed.
        String inherited = inheritedVariable();
        assertNotEquals("<unset>", text(ToolProcess.run(command("env", inherited)).stdout()), inherited + " is inherited");
        assertEquals("<unset>", text(ToolProcess.run(command("env", inherited).withEnvironment(ToolProcess.Environment.inherited().without(inherited))).stdout()));
        assertEquals("<unset>", text(ToolProcess.run(command("env", inherited)
                .withEnvironment(ToolProcess.Environment.inherited().removing(each -> each.equals(inherited)))).stdout()));
    }

    /** A variable of this process that neither the JVM nor the OS loader needs. */
    private static String inheritedVariable() {
        Set<String> needed = ChildJvm.LOADER_VARIABLES;
        return System.getenv().keySet().stream().filter(key -> key.matches("[A-Za-z_][A-Za-z0-9_]*") && !needed.contains(key.toLowerCase(Locale.ROOT)))
                .findFirst().orElseThrow(() -> new AssertionFailedError("this process has no variable to remove"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0917")
    void anEnvironmentThatIsNotInheritedHoldsOnlyWhatIsSet() throws Exception {
        Map<String, String> needed = new java.util.HashMap<>(System.getenv());
        needed.keySet().removeIf(key -> !ChildJvm.LOADER_VARIABLES.contains(key.toLowerCase(Locale.ROOT)));
        ToolProcess.Result result = ToolProcess.run(command("env", inheritedVariable()).withEnvironment(ToolProcess.Environment.empty().setting(needed)));
        assertExit(0, result);
        assertEquals("<unset>", text(result.stdout()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0918")
    void inputBytesReachTheToolUnchanged() throws Exception {
        byte[] every = new byte[2 * MIB];
        for (int i = 0; i < every.length; i++) {
            every[i] = (byte) i;
        }
        ToolProcess.Result result = ToolProcess.run(command("echo-input").withStdin(ToolProcess.Stdin.bytes(every)));
        assertExit(0, result);
        assertArrayEquals(every, result.stdout().bytes(), "the bytes came back changed");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0376")
    void aToolThatDoesNotReadItsInputStillReportsHowItEnded() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("fail").withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB])));
        assertExit(3, result);
        assertEquals("boom", text(result.stderr()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0377")
    void aDeadlineHoldsForAToolThatDoesNotReadItsInput() throws Exception {
        Path sleeperPid = temporary.resolve("unread.pid");
        ToolProcess.Result result = ToolProcess.run(command(Duration.ofMillis(200), "sleep", sleeperPid.toString())
                .withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB])));
        assertTrue(result.timedOut());
    }

    // TODO-CASE A file that takes an output of a tool is made readable and writable by its owner alone.
    @Test
    void aNewOutputFileIsItsOwnersAlone() throws Exception {
        Path output = temporary.resolve("private.out");
        ToolProcess.Result result = ToolProcess.run(command("say", "0").withOutput(ToolProcess.Capture.file(output), ToolProcess.Capture.discard()));
        assertExit(0, result);
        assertTrue(ForeignAccess.isOwnerOnly(output));
        assertEquals("out-text", Files.readString(output));
    }

    // TODO-CASE An output file that others may use gives way to a new file of its owner alone, and a private one is written over.
    @Test
    void anOutputFileThatOthersMayUseIsMadeAnew() throws Exception {
        Path output = Files.writeString(temporary.resolve("open.out"), "before");
        Path held = Files.createLink(temporary.resolve("open.held"), output);
        ForeignAccess.grantRead(output);
        var run = command("say", "0").withOutput(ToolProcess.Capture.file(output), ToolProcess.Capture.discard());

        ToolProcess.run(run);

        assertTrue(ForeignAccess.isOwnerOnly(output));
        assertEquals("out-text", Files.readString(output));
        assertEquals("before", Files.readString(held), "the file that was open to others never gets the output");

        Path kept = Files.createLink(temporary.resolve("private.held"), output);
        Files.writeString(output, "earlier");
        ToolProcess.run(run);
        assertEquals("out-text", Files.readString(kept), "a private file is written over, not replaced");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0919")
    void aToolWithoutInputSeesTheEndOfItAtOnce() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("echo-input"));
        assertExit(0, result);
        assertEquals(0, result.stdout().bytes().length);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0378")
    void aFileCanBeTheInputAndAFileCanTakeTheOutput() throws Exception {
        Path input = Files.writeString(temporary.resolve("in.txt"), "from a file");
        Path output = temporary.resolve("out.txt");
        ToolProcess.Result result = ToolProcess.run(command("echo-input").withStdin(ToolProcess.Stdin.file(input))
                .withOutput(ToolProcess.Capture.file(output), ToolProcess.Capture.discard()));
        assertExit(0, result);
        assertEquals("from a file", Files.readString(output));
        assertEquals(0, result.stdout().bytes().length);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0920")
    void theToolRunsInTheDirectoryItWasGiven() throws Exception {
        Path directory = Files.createDirectory(temporary.resolve("work")).toRealPath();
        ToolProcess.Result result = ToolProcess.run(command("cwd").inDirectory(directory));
        assertEquals(directory, Path.of(text(result.stdout())).toRealPath());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0921")
    void stderrIsMergedDiscardedOrLeftToTheParent() throws Exception {
        var head = ToolProcess.Capture.bytes(MIB, ToolProcess.Overflow.FAIL);
        String merged = text(ToolProcess.run(command("say", "0").withOutput(head, ToolProcess.Capture.mergedIntoStdout())).stdout());
        assertTrue(merged.contains("out-text") && merged.contains("err-text"), merged);
        assertEquals("out-text", text(ToolProcess.run(command("say", "0").withOutput(head, ToolProcess.Capture.discard())).stdout()));
        assertEquals("out-text", text(ToolProcess.run(command("say", "0").withOutput(head, ToolProcess.Capture.inherit())).stdout()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0922")
    void hugeTimeoutDoesNotOverflowNanoConversion() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command(Duration.ofDays(200_000), "say", "0"));
        assertExit(0, result);
        assertEquals("out-text", text(result.stdout()));
    }

    /** The tool has started another process, as a launcher starts a server: both end with the caller's interrupt. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0923")
    void interruptingTheWaitingCallerKillsTheToolAndWhatItStartedAndPropagatesTheInterrupt() throws Exception {
        Path toolPid = temporary.resolve("tool.pid");
        Path startedPid = temporary.resolve("started.pid");
        var tree = command("tree", toolPid.toString(), startedPid.toString());
        FutureTask<ToolProcess.Result> run = new FutureTask<>(() -> ToolProcess.run(tree));
        Thread runner = new Thread(run);
        runner.start();
        List<ProcessHandle> processes = new ArrayList<>();
        for (Path file : List.of(toolPid, startedPid)) {
            processes.add(ProcessHandle.of(pid(file)).orElseThrow());
        }
        runner.interrupt();
        assertInstanceOf(InterruptedException.class, assertThrows(ExecutionException.class, () -> run.get(30, TimeUnit.SECONDS)).getCause());
        for (ProcessHandle process : processes) {
            process.onExit().get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0379")
    void aReaderThatCannotBeStartedEndsTheToolAndWhatItStarted() throws Exception {
        Path toolPid = temporary.resolve("tool.pid");
        Path startedPid = temporary.resolve("started.pid");
        List<ProcessHandle> processes = new ArrayList<>();
        List<Thread> readers = new ArrayList<>();
        AtomicInteger asked = new AtomicInteger();
        ThreadFactory second = task -> {
            if (asked.incrementAndGet() > 1) {
                try {
                    for (Path file : List.of(toolPid, startedPid)) {
                        processes.add(ProcessHandle.of(pid(file)).orElseThrow());
                    }
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
                throw new OutOfMemoryError("no thread");
            }
            Thread reader = Thread.ofVirtual().unstarted(task);
            readers.add(reader);
            return reader;
        };

        assertThrows(OutOfMemoryError.class, () -> ToolProcess.run(command("tree", toolPid.toString(), startedPid.toString()), second));

        assertEquals(2, processes.size());
        for (ProcessHandle process : processes) {
            assertDead(process.pid());
        }
        for (Thread reader : readers) {
            assertFalse(reader.isAlive());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0380")
    void aProcessTheToolLeftHoldingThePipesDoesNotHoldTheCallAndIsLeftRunning() throws Exception {
        Path leftover = temporary.resolve("leftover.pid");
        try {
            ToolProcess.Result result = ToolProcess.run(command("leave", leftover.toString()).withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB])));
            assertExit(0, result);
            assertEquals("started", text(result.stdout()));
            assertTrue(ProcessHandle.of(pid(leftover)).map(ProcessHandle::isAlive).orElse(false), "the deadline did not pass, so what the tool started is left");
        } finally {
            end(leftover);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0381")
    void whatTheToolLeftRunningIsEndedWhenTheCommandAsksForIt() throws Exception {
        Assumptions.assumeTrue(systemNamesTheChildOfAnEndedProcess(), "this system hands the children of an ended process to another one");
        Path leftover = temporary.resolve("leftover.pid");
        try {
            ToolProcess.Result result = ToolProcess.run(command("leave", leftover.toString()).withLeftovers(ToolProcess.Leftovers.END_ALWAYS));
            assertExit(0, result);
            assertEquals(List.of(), result.survivors());
            assertDead(pid(leftover));
        } finally {
            end(leftover);
        }
    }

    /** Whether the child of an ended process is still listed beneath it, as where the parent's id stays on it. */
    private boolean systemNamesTheChildOfAnEndedProcess() throws Exception {
        Path leftover = temporary.resolve("probe.pid");
        try {
            Process leader = new ProcessBuilder(probe("leave", leftover.toString())).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            assertTrue(leader.waitFor(LONG));
            long child = pid(leftover);
            return leader.toHandle().descendants().anyMatch(each -> each.pid() == child);
        } finally {
            end(leftover);
        }
    }

    // TODO-CASE A command refuses a blank program and a NUL character in any word without repeating the word.
    @Test
    void aCommandRefusesABlankProgramAndANulWithoutQuotingIt() {
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of(""), LONG, GRACE, WAIT));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of(" "), LONG, GRACE, WAIT));
        var refused = assertThrows(IllegalArgumentException.class, () -> ToolProcess.Command.of(List.of("cmd", "private\0word"), LONG, GRACE, WAIT));
        assertFalse(refused.getMessage().contains("private"), refused.getMessage());
    }

    // TODO-CASE Input that the tool read to its end is told as delivered, and so is no input at all.
    @Test
    void inputThatTheToolReadIsToldAsDelivered() throws Exception {
        assertTrue(ToolProcess.run(command("echo-input").withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB]))).inputDelivered());
        assertTrue(ToolProcess.run(command("say", "0")).inputDelivered());
        Path file = Files.writeString(temporary.resolve("delivered.in"), "x");
        assertTrue(ToolProcess.run(command("echo-input").withStdin(ToolProcess.Stdin.file(file))).inputDelivered());
    }

    // TODO-CASE Input that a tool ended without reading is told as not delivered.
    @Test
    void inputThatTheToolNeverReadIsToldAsNotDelivered() throws Exception {
        assertFalse(ToolProcess.run(command("fail").withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB]))).inputDelivered());
    }

    // TODO-CASE A process that holds the input pipe and does not read it does not hold the run, and the input is told as not delivered.
    @Test
    void aProcessThatHoldsTheInputDoesNotHoldTheRun() throws Exception {
        Path leftover = temporary.resolve("holder.pid");
        try {
            var holding = ToolProcess.Command.of(probe("leave", leftover.toString()), LONG, GRACE, Duration.ofSeconds(2))
                    .withStdin(ToolProcess.Stdin.bytes(new byte[4 * MIB]));
            assertFalse(ToolProcess.run(holding).inputDelivered());
        } finally {
            end(leftover);
        }
    }

    // TODO-CASE A tool that ended past its output limit and left a process running has that process ended.
    @Test
    void whatAToolPastItsLimitLeftRunningIsEnded() throws Exception {
        Assumptions.assumeTrue(systemNamesTheChildOfAnEndedProcess(), "this system hands the children of an ended process to another one");
        Path leftover = temporary.resolve("over.pid");
        try {
            ToolProcess.Result result = ToolProcess.run(command("leave", leftover.toString())
                    .withOutput(ToolProcess.Capture.bytes(1, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard()));
            assertTrue(result.overflowed());
            assertDead(pid(leftover));
        } finally {
            end(leftover);
        }
    }

    // TODO-CASE Integer.MAX_VALUE is an output limit that keeps everything, and a cut output is marked.
    @Test
    void theLargestLimitIsNoLimit() throws Exception {
        var unlimited = ToolProcess.Capture.bytes(Integer.MAX_VALUE, ToolProcess.Overflow.KEEP_HEAD);
        ToolProcess.Result result = ToolProcess.run(command("flood", Integer.toString(2 * MIB)).withOutput(unlimited, ToolProcess.Capture.discard()));
        assertEquals(2 * MIB, result.stdout().bytes().length);
        assertFalse(result.stdout().truncated());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0382")
    void anAncestorIsNeverEnded() throws Exception {
        ToolProcess.Result result = ToolProcess.run(command("guard"));
        assertExit(0, result);
        assertEquals("kept=true alive", text(result.stdout()));
    }
}
