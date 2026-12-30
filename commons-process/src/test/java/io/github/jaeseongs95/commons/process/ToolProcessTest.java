// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opentest4j.AssertionFailedError;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * {@link ToolProcess} with real child JVMs ({@link ToolProcessProbe}); nothing here needs a shell or an OS tool.
 *
 * <pre>
 * Case                         Input                                   Expected
 * ends normally                say 0                                   Finished(0, "out-text" + stderr per mode)
 * ends with a code             say 7                                   Finished(7, ...)
 * deadline                     sleep 120s, deadline 5s                 TimedOut within the wait, child dead
 * deadline, grandchild         tree (child starts a sleeping child)    TimedOut, child and grandchild dead
 * large output                 flood 8 MiB                             Finished, 8 MiB exactly, no stall
 * output limit                 flood-forever, limit 1 MiB              Overflowed, child dead
 * output over limit at end     flood 2 MiB, limit 1 MiB                Overflowed
 * output at limit              flood 1 MiB, limit 1 MiB                Finished
 * environment                  env NAME with value / null              the value / removed
 * input bytes                  echo-input with 0..255 bytes            the same bytes back
 * directory                    cwd in a temp directory                 that directory
 * cannot start                 a program that is not there             IOException
 * stderr MERGE / DISCARD / INHERIT  say 0                              both / stdout only / stdout only
 * </pre>
 */
@VeridgerKind("UNIT")
class ToolProcessTest {
    private static final Duration LONG = Duration.ofMinutes(2);
    private static final Duration KILL_GRACE = Duration.ofSeconds(10);

    @TempDir
    Path temporary;

    private Path scratchHome;

    @BeforeEach
    void prepareScratchHome() throws IOException {
        scratchHome = ScratchHomes.ownerOnly(temporary);
    }

    private ToolProcess.Outcome run(ToolProcess.Request request) throws IOException, InterruptedException {
        return ToolProcess.run(request, scratchHome, ScratchHomes.PREFIX, KILL_GRACE);
    }

    /** The tool itself lists the home while it runs: the scratch of its run is there, and gone after it. */
    @Test
    void theScratchOfARunIsInTheHomeItWasGivenAndIsRemovedWithTheRun() throws Exception {
        String seen = text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "list", scratchHome.toString()))));
        assertTrue(seen.matches("\\.tool-scratch-\\w+"), seen);
        try (var entries = Files.list(scratchHome)) {
            assertEquals(List.of(), entries.toList());
        }
    }

    private static List<String> probe(String... arguments) {
        return ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments(arguments).command();
    }

    private static ToolProcess.Request request(ToolProcess.Stderr stderr, Duration timeout, String... arguments) {
        return ToolProcess.Request.of(probe(arguments), stderr, timeout);
    }

    private static ToolProcess.Finished finished(ToolProcess.Outcome outcome) {
        return switch (outcome) {
            case ToolProcess.Finished done -> done;
            case ToolProcess.TimedOut _ -> throw new AssertionFailedError("the tool did not finish within its deadline");
            case ToolProcess.Overflowed _ -> throw new AssertionFailedError("the tool wrote more than its limit");
        };
    }

    private static String text(ToolProcess.Finished done) {
        byte[] output = done.output();
        assertNotNull(output);
        return new String(output, StandardCharsets.UTF_8);
    }

    private static long pid(Path file) throws IOException {
        assertTrue(Files.exists(file), "the child had not started when it was killed: " + file);
        return Long.parseLong(Files.readString(file));
    }

    private static void assertDead(long pid) throws InterruptedException, ExecutionException, TimeoutException {
        var handle = ProcessHandle.of(pid);
        if (handle.isPresent()) {
            handle.get().onExit().get(10, TimeUnit.SECONDS);
        }
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "process " + pid + " is still alive");
    }

    @Test
    void arrayRecordsCompareContentsAndDoNotPrintBytes() {
        byte[] first = "private-output".getBytes(StandardCharsets.UTF_8);
        byte[] same = first.clone();
        byte[] different = "different".getBytes(StandardCharsets.UTF_8);
        var request = ToolProcess.Request.of(List.of("program"), ToolProcess.Stderr.DISCARD, LONG).withInput(first);
        var equalRequest = request.withInput(same);
        assertEquals(request, equalRequest);
        assertEquals(request.hashCode(), equalRequest.hashCode());
        assertNotEquals(request, request.withInput(different));
        assertNotEquals(request, request.withInput(null));
        assertFalse(request.toString().contains("private-output"));
        assertFalse(request.toString().contains(java.util.Arrays.toString(first)));

        var result = new ToolProcess.Finished(0, first);
        var equalResult = new ToolProcess.Finished(0, same);
        assertEquals(result, equalResult);
        assertEquals(result.hashCode(), equalResult.hashCode());
        assertNotEquals(result, new ToolProcess.Finished(0, different));
        assertNotEquals(result, new ToolProcess.Finished(1, same));
        assertThrows(NullPointerException.class, () -> new ToolProcess.Finished(0, null));
        assertFalse(result.toString().contains("private-output"));
        assertFalse(result.toString().contains(java.util.Arrays.toString(first)));

        // Defensive byte[] copy on construction and accessors
        first[0] = 'X';
        assertArrayEquals(same, request.input());
        assertArrayEquals(same, result.output());
        byte[] leakedInput = request.input();
        assertNotNull(leakedInput);
        leakedInput[0] = 'Y';
        assertArrayEquals(same, request.input());
        byte[] leakedOutput = result.output();
        leakedOutput[0] = 'Z';
        assertArrayEquals(same, result.output());
    }

    @Test
    void aToolThatEndsReturnsItsExitCodeAndOutput() throws Exception {
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "say", "0")));
        assertEquals(0, done.exitCode());
        assertEquals("out-text", text(done));
    }

    @Test
    void aNonZeroExitCodeIsAResultNotAnError() throws Exception {
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "say", "7")));
        assertEquals(7, done.exitCode());
        assertEquals("out-text", text(done));
    }

    /** The tool sleeps for two minutes, so it cannot end by itself; how far it had come when the time was up does not matter. */
    @Test
    void aToolPastItsDeadlineIsTimedOutAndKilled() throws Exception {
        List<ProcessHandle> before = ProcessHandle.current().children().toList();
        ToolProcess.Outcome outcome = run(request(ToolProcess.Stderr.DISCARD, Duration.ofMillis(200), "sleep", temporary.resolve("sleeper.pid").toString()));
        assertEquals(new ToolProcess.TimedOut(), outcome);
        assertEquals(List.of(), ProcessHandle.current().children().filter(child -> !before.contains(child) && child.isAlive()).toList(), "the tool is gone");
    }

    /** The tool has started another process, as a launcher starts a server: the deadline ends both, and the run is told as timed out. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0003")
    void aToolPastItsDeadlineIsTimedOutAndKilledWithWhatItStarted() throws Exception {
        Path toolPid = temporary.resolve("tool.pid");
        Path startedPid = temporary.resolve("started.pid");
        // Long enough for both JVMs to start and write their ids, and far below the two minutes they sleep.
        ToolProcess.Request tree = request(ToolProcess.Stderr.DISCARD, Duration.ofSeconds(20), "tree", toolPid.toString(), startedPid.toString());
        FutureTask<ToolProcess.Outcome> run = new FutureTask<>(() -> run(tree));
        Thread.ofVirtual().start(run);
        List<ProcessHandle> processes = new ArrayList<>();
        for (Path file : List.of(toolPid, startedPid)) {
            processes.add(ProcessHandle.of(Long.parseLong(Awaiting.textOf(file, LONG))).orElseThrow());
        }

        assertEquals(new ToolProcess.TimedOut(), run.get(LONG.toSeconds(), TimeUnit.SECONDS));
        for (ProcessHandle process : processes) {
            assertDead(process.pid());
        }
    }

    @Test
    void aLargeOutputDoesNotStopTheToolAndArrivesWhole() throws Exception {
        long size = 8L * 1024 * 1024;
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "flood", Long.toString(size))));
        assertEquals(0, done.exitCode());
        byte[] output = done.output();
        assertNotNull(output);
        assertEquals(size, output.length);
    }

    @Test
    void aToolThatKeepsWritingPastTheLimitIsOverflowedAndKilled() throws Exception {
        Path pidFile = temporary.resolve("flooder.pid");
        ToolProcess.Outcome outcome = run(request(ToolProcess.Stderr.DISCARD, LONG, "flood-forever", pidFile.toString()).limitedTo(1024 * 1024));
        assertEquals(new ToolProcess.Overflowed(), outcome);
        assertDead(pid(pidFile));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 10})
    void anOutputOverTheLimitWhenTheToolEndsIsOverflowedAndOneAtTheLimitIsNot(long limit) throws Exception {
        assertEquals(new ToolProcess.Overflowed(), run(request(ToolProcess.Stderr.DISCARD, LONG, "flood", Long.toString(limit + 1)).limitedTo(limit)));
        byte[] output = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "flood", Long.toString(limit)).limitedTo(limit))).output();
        assertNotNull(output);
        assertEquals(limit, output.length);
    }

    @Test
    void theEnvironmentIsOverriddenAndANullValueRemovesTheVariable() throws Exception {
        String name = "COMMONS_TOOL_PROCESS_TEST";
        Map<String, String> set = new HashMap<>();
        set.put(name, "given");
        assertEquals("given", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", name).withEnvironment(set)))));
        assertEquals("<unset>", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", name)))));
        // A variable this process has and the child inherits, that the JVM and the OS loader do not need: it is there, then removed by a null.
        Set<String> needed = ChildJvm.LOADER_VARIABLES;
        String inherited = System.getenv().keySet().stream().filter(key -> key.matches("[A-Za-z_][A-Za-z0-9_]*") && !needed.contains(key.toLowerCase(Locale.ROOT)))
                .findFirst().orElseThrow(() -> new AssertionFailedError("this process has no variable to remove"));
        assertNotEquals("<unset>", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited)))), inherited + " is inherited");
        Map<String, String> removed = new HashMap<>();
        removed.put(inherited, null);
        assertEquals("<unset>", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited).withEnvironment(removed)))));
    }

    @Test
    void inputBytesReachTheToolUnchanged() throws Exception {
        byte[] every = new byte[256];
        for (int i = 0; i < every.length; i++) {
            every[i] = (byte) i;
        }
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "echo-input").withInput(every)));
        assertEquals(0, done.exitCode());
        assertArrayEquals(every, done.output(), "the bytes came back changed");
    }

    @Test
    void aToolWithoutInputSeesTheEndOfItAtOnce() throws Exception {
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "echo-input")));
        assertEquals(0, done.exitCode());
        byte[] output = done.output();
        assertNotNull(output);
        assertEquals(0, output.length);
    }

    @Test
    void theToolRunsInTheDirectoryItWasGiven() throws Exception {
        Path directory = Files.createDirectory(temporary.resolve("work")).toRealPath();
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "cwd").inDirectory(directory)));
        assertEquals(directory, Path.of(text(done)).toRealPath());
    }

    @Test
    void stderrIsMergedDiscardedOrLeftToTheParent() throws Exception {
        String merged = text(finished(run(request(ToolProcess.Stderr.MERGE, LONG, "say", "0"))));
        assertTrue(merged.contains("out-text") && merged.contains("err-text"), merged);
        assertEquals("out-text", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "say", "0")))));
        assertEquals("out-text", text(finished(run(request(ToolProcess.Stderr.INHERIT, LONG, "say", "0")))));
    }

    @Test
    void hugeTimeoutDoesNotOverflowNanoConversion() throws Exception {
        ToolProcess.Finished done = finished(run(request(ToolProcess.Stderr.DISCARD, Duration.ofDays(200_000), "say", "0")));
        assertEquals(0, done.exitCode());
        assertEquals("out-text", text(done));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0016")
    void caseVariantInheritedEnvironmentIsHandledAccordingToHostCaseSensitivity() throws Exception {
        Set<String> needed = ChildJvm.LOADER_VARIABLES;
        String inherited = System.getenv().keySet().stream()
                .filter(key -> key.matches("[A-Za-z_][A-Za-z0-9_]*") && key.chars().anyMatch(Character::isLetter)
                        && !needed.contains(key.toLowerCase(Locale.ROOT)))
                .findFirst().orElseThrow(() -> new AssertionFailedError("this process has no lettered variable"));
        String original = System.getenv(inherited);
        String swapped = swapAsciiCase(inherited);
        Map<String, String> removed = new HashMap<>();
        removed.put(swapped, null);
        Map<String, String> overridden = new HashMap<>();
        overridden.put(swapped, "replaced");
        if (EnvironmentNames.hostIgnoresCase()) {
            assertEquals("<unset>", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited).withEnvironment(removed)))));
            assertEquals("replaced", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited).withEnvironment(overridden)))));
        } else {
            assertEquals(original, text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited).withEnvironment(removed)))));
            assertEquals("replaced", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", swapped).withEnvironment(overridden)))));
            Map<String, String> exactRemoved = new HashMap<>();
            exactRemoved.put(inherited, null);
            assertEquals("<unset>", text(finished(run(request(ToolProcess.Stderr.DISCARD, LONG, "env", inherited).withEnvironment(exactRemoved)))));
        }
    }

    private static String swapAsciiCase(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            out.append(Character.isUpperCase(ch) ? Character.toLowerCase(ch) : Character.toUpperCase(ch));
        }
        return out.toString();
    }
}
