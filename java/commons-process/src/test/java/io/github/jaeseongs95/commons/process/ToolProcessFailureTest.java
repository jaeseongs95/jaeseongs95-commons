// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link ToolProcess#run} does when something goes wrong, over a {@link FakeChild}, so that the failure comes at an exact place on every system. */
@VeridgerKind("UNIT")
class ToolProcessFailureTest {
    private static final long PID = 900_000_000;
    private static final Duration SHORT = Duration.ofMillis(10);

    private static FakeChild running(long pid) {
        return new FakeChild(new FakeChild.Handle(pid, Instant.now().minusSeconds(10)));
    }

    private static FakeChild ended(long pid) {
        FakeChild child = running(pid);
        child.handle.finish();
        return child;
    }

    private static ToolProcess.Command command() {
        var capture = ToolProcess.Capture.bytes(1024, ToolProcess.Overflow.FAIL);
        return ToolProcess.Command.of(List.of("tool"), Duration.ofMinutes(2), Duration.ZERO, SHORT).withOutput(capture, capture);
    }

    private static ToolProcess.Result run(ToolProcess.Command command, FakeChild child) throws IOException, InterruptedException {
        return ToolProcess.run(command, Thread.ofVirtual().factory(), UnaryOperator.identity(), _ -> child);
    }

    // TODO-CASE A tool that ended by itself past its output limit has what it left running ended.
    @Test
    void aToolThatEndedPastItsLimitHasWhatItStartedEnded() throws Exception {
        FakeChild child = ended(PID + 10);
        var left = new FakeChild.Handle(PID + 11, Instant.now().minusSeconds(9));
        left.parent = child.handle;
        child.handle.below.add(left);
        child.stdout = new ByteArrayInputStream("12345".getBytes(StandardCharsets.UTF_8));
        var limited = command().withOutput(ToolProcess.Capture.bytes(4, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard());

        ToolProcess.Result result = run(limited, child);

        assertTrue(result.overflowed());
        assertEquals(OptionalInt.empty(), result.exitCode());
        assertFalse(left.isAlive(), "what the tool left is ended");
        assertEquals(List.of(), result.survivors());
    }

    // TODO-CASE A standard input of a tool without input that cannot be closed fails the run as started and ends the tool.
    @Test
    void aStandardInputThatCannotBeClosedFailsTheRunAndEndsTheTool() {
        FakeChild child = running(PID + 20);
        IOException closeFailure = new IOException("close failure");
        child.stdin = new OutputStream() {
            @Override
            public void write(int value) {
            }

            @Override
            public void close() throws IOException {
                throw closeFailure;
            }
        };

        var failure = assertThrows(ToolProcess.RunFailure.class, () -> run(command(), child));

        assertTrue(failure.started());
        assertSame(closeFailure, failure.getCause());
        assertFalse(child.handle.isAlive());
    }

    static Stream<Throwable> waitFailures() {
        return Stream.of(new IllegalStateException("wait failure"), new LinkageError("wait failure"));
    }

    // TODO-CASE A failure or an Error of the wait ends the tool and stays the failure of the run.
    @ParameterizedTest
    @MethodSource("waitFailures")
    void aFailureOfTheWaitEndsTheToolAndStaysTheFailure(Throwable waitFailure) {
        FakeChild child = running(PID + 30);
        child.waitFailure = waitFailure;

        Throwable thrown = assertThrows(Throwable.class, () -> run(command(), child));

        assertSame(waitFailure, thrown);
        assertFalse(child.handle.isAlive());
    }

    // TODO-CASE A failure while a failed run is cleaned up is suppressed in the failure of the run.
    @Test
    void aFailureOfTheCleanUpIsSuppressedInTheFailureOfTheRun() {
        FakeChild child = running(PID + 40);
        IllegalStateException waitFailure = new IllegalStateException("wait failure");
        IllegalArgumentException killFailure = new IllegalArgumentException("kill failure");
        child.waitFailure = waitFailure;
        child.handle.killFailure = killFailure;

        var thrown = assertThrows(IllegalStateException.class, () -> run(command(), child));

        assertSame(waitFailure, thrown);
        assertArrayEquals(new Throwable[] {killFailure}, thrown.getSuppressed());
    }

    // TODO-CASE Processes that a failed run could not end are logged as a warning.
    @Test
    void processesThatAFailedRunCannotEndAreLoggedAsAWarning() {
        FakeChild child = running(PID + 50);
        child.handle.stubborn = true;
        child.waitFailure = new IllegalStateException("wait failure");
        List<String> warnings = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel() == Level.WARNING && record.getParameters() != null) {
                    warnings.add(String.valueOf(record.getParameters()[0]));
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger logger = Logger.getLogger(ToolProcess.class.getName());
        logger.addHandler(handler);
        try {
            assertThrows(IllegalStateException.class, () -> run(command(), child));
        } finally {
            logger.removeHandler(handler);
        }

        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("pid " + child.pid())), warnings.toString());
    }

    // TODO-CASE When both outputs cannot be read the second failure is suppressed in the first.
    @Test
    void whenBothOutputsCannotBeReadTheSecondFailureIsKept() {
        FakeChild child = ended(PID + 60);
        AtomicInteger pipe = new AtomicInteger();
        UnaryOperator<InputStream> unreadable = source -> {
            String name = "pipe " + pipe.incrementAndGet();
            return new FilterInputStream(source) {
                @Override
                public int available() throws IOException {
                    throw new IOException(name);
                }
            };
        };

        var failure = assertThrows(ToolProcess.RunFailure.class,
                () -> ToolProcess.run(command(), Thread.ofVirtual().factory(), unreadable, _ -> child));

        Throwable first = failure.getCause();
        assertNotNull(first);
        assertAll(() -> assertEquals("pipe 1", first.getMessage()),
                () -> assertEquals(List.of("pipe 2"), Stream.of(first.getSuppressed()).map(Throwable::getMessage).toList()));
    }

    static Stream<Throwable> readFailures() {
        return Stream.of(new IllegalStateException("read failure"), new LinkageError("read failure"));
    }

    /** A pipe whose reading throws {@code failure}, which is not an I/O failure. */
    private static InputStream throwing(Throwable failure) {
        return new InputStream() {
            @Override
            public int read() {
                return -1;
            }

            @Override
            public int available() {
                if (failure instanceof Error error) {
                    throw error;
                }
                throw (RuntimeException) failure;
            }
        };
    }

    // TODO-CASE A read that throws something other than an I/O failure fails the run instead of returning a cut output.
    @ParameterizedTest
    @MethodSource("readFailures")
    void aReadThatThrowsAnythingFailsTheRun(Throwable readFailure) {
        FakeChild child = ended(PID + 70);
        child.stdout = throwing(readFailure);

        var failure = assertThrows(ToolProcess.RunFailure.class, () -> run(command(), child));

        Throwable cause = failure.getCause();
        assertNotNull(cause);
        assertSame(readFailure, cause.getCause());
    }

    // TODO-CASE A long output reader tells of a read that threw something other than an I/O failure.
    @ParameterizedTest
    @MethodSource("readFailures")
    void aProcessOutputTellsOfAReadThatThrewAnything(Throwable readFailure, @TempDir Path logs) throws IOException {
        FakeChild child = ended(PID + 80);
        child.stdout = throwing(readFailure);

        ProcessOutput output = ProcessOutput.of(child, Duration.ofSeconds(30), LogFile.create(logs.resolve("out"), 1024), LogFile.create(logs.resolve("err"), 1024), 16, 16)
                .finish(UnaryOperator.identity());

        IOException told = output.stdout().readFailure();
        assertNotNull(told);
        assertSame(readFailure, told.getCause());
    }

    // TODO-CASE An unlimited head or tail keeps the whole output of a long process.
    @ParameterizedTest
    @MethodSource("unlimited")
    void anUnlimitedProcessOutputKeepsEverything(int headBytes, int tailBytes, @TempDir Path logs) throws IOException {
        FakeChild child = ended(PID + 90);
        byte[] written = new byte[100_000];
        for (int i = 0; i < written.length; i++) {
            written[i] = (byte) i;
        }
        child.stdout = new ByteArrayInputStream(written);

        ProcessOutput.Kept kept = ProcessOutput
                .of(child, Duration.ofSeconds(30), LogFile.create(logs.resolve("out"), 1024), LogFile.create(logs.resolve("err"), 1024), headBytes, tailBytes)
                .finish(UnaryOperator.identity()).stdout();

        assertEquals(0, kept.omitted());
        byte[] whole = new byte[kept.head().length + kept.tail().length];
        System.arraycopy(kept.head(), 0, whole, 0, kept.head().length);
        System.arraycopy(kept.tail(), 0, whole, kept.head().length, kept.tail().length);
        assertArrayEquals(written, whole);
    }

    static Stream<Arguments> unlimited() {
        return Stream.of(Arguments.of(Integer.MAX_VALUE, Integer.MAX_VALUE),
                Arguments.of(0, Integer.MAX_VALUE), Arguments.of(7, Integer.MAX_VALUE));
    }
}
