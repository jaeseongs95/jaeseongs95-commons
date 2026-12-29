// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.With;
import org.jspecify.annotations.Nullable;

/**
 * Runs OS tools. {@link #run(Request, Path, String)} captures output in a file with a deadline and an optional output limit. This keeps an inherited
 * output handle from holding up the caller and prevents a full pipe from stopping the tool. A tool that overruns the deadline or limit
 * is killed with everything it started. {@link #startStdio(List, Path, Map)} provides the streams for a live host protocol, whose caller
 * controls the protocol deadline and owns the process lifetime.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ToolProcess {
    private static final System.Logger LOG = System.getLogger(ToolProcess.class.getName());
    /** The poll step of the wait: how often the output size is looked at and how late a deadline can be noticed. */
    private static final long POLL_MILLIS = 25;
    /** How long a kill waits for the ended tool to be gone, so that a process the system cannot end does not hold the caller. */
    private static final long REAP_SECONDS = 10;
    /** How often a kill looks below the tool before it ends the tool itself; a tool that starts a new process at every look is ended after that. */
    private static final int KILL_LOOKS = 8;

    /** What happens to the tool's error stream. */
    public enum Stderr {
        /** Into the output, in the order the tool wrote it. */
        MERGE,
        /** Dropped. */
        DISCARD,
        /** This process's own error stream. */
        INHERIT
    }

    /**
     * What to run. {@code directory} and {@code input} may be null; a null value in {@code environment} removes that variable from the child's. An environment value may be a secret
     * (a token, a password), so the text of a request names the variables and shows no value. Command arguments are visible in the operating system's process list and included in
     * {@link #toString()}, so secrets belong in environment variables or input rather than command arguments.
     */
    public record Request(List<String> command, @Nullable Path directory, @With Map<String, @Nullable String> environment, @With byte @Nullable [] input, Stderr stderr, Duration timeout, long maxOutputBytes,
            boolean inheritEnvironment) {
        /** No output limit. */
        public static final long UNLIMITED = Long.MAX_VALUE;

        /** Existing callers inherit their environment; session-targeted transports explicitly opt out below. */
        public Request(List<String> command, @Nullable Path directory, Map<String, @Nullable String> environment, byte @Nullable [] input, Stderr stderr, Duration timeout, long maxOutputBytes) {
            this(command, directory, environment, input, stderr, timeout, maxOutputBytes, true);
        }

        public Request {
            if (command.isEmpty()) {
                throw new IllegalArgumentException("A command needs a program.");
            }
            if (timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("A command needs a deadline: " + timeout);
            }
            if (maxOutputBytes < 0) {
                throw new IllegalArgumentException("The output limit is not negative: " + maxOutputBytes);
            }
            command = List.copyOf(command);
            // not Map.copyOf, which refuses null values: a null value is how a request removes a variable
            environment = Collections.unmodifiableMap(new LinkedHashMap<>(environment));
        }

        public static Request of(List<String> command, Stderr stderr, Duration timeout) {
            return new Request(command, null, Map.of(), null, stderr, timeout, UNLIMITED);
        }

        public Request inDirectory(Path newDirectory) {
            return new Request(command, newDirectory, environment, input, stderr, timeout, maxOutputBytes, inheritEnvironment);
        }

        public Request limitedTo(long bytes) {
            return new Request(command, directory, environment, input, stderr, timeout, bytes, inheritEnvironment);
        }

        public Request withoutInheritedEnvironment() {
            return new Request(command, directory, environment, input, stderr, timeout, maxOutputBytes, false);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Request(var otherCommand, var otherDirectory, var otherEnvironment, var otherInput, var otherStderr,
                    var otherTimeout, var otherMaxOutputBytes, var otherInheritEnvironment))) return false;
            return maxOutputBytes == otherMaxOutputBytes && inheritEnvironment == otherInheritEnvironment
                    && Objects.equals(command, otherCommand) && Objects.equals(directory, otherDirectory)
                    && Objects.equals(environment, otherEnvironment) && Arrays.equals(input, otherInput)
                    && stderr == otherStderr && Objects.equals(timeout, otherTimeout);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(command, directory, environment, stderr, timeout, maxOutputBytes, inheritEnvironment) + Arrays.hashCode(input);
        }

        @Override
        public String toString() {
            // the names only: a value may be a secret
            String variables = environment.entrySet().stream()
                    .map(variable -> variable.getKey() + "=" + (variable.getValue() == null ? "<unset>" : "<hidden>"))
                    .collect(Collectors.joining(", ", "{", "}"));
            return "Request[command=" + command + ", directory=" + directory + ", environment=" + variables
                    + ", input=" + (input == null ? "null" : "<" + input.length + " bytes>") + ", stderr=" + stderr
                    + ", timeout=" + timeout + ", maxOutputBytes=" + maxOutputBytes + ", inheritEnvironment=" + inheritEnvironment + "]";
        }
    }

    /** How a run ended. */
    public sealed interface Outcome {
    }

    /** The tool ended by itself, with any exit code; {@code output} is all it wrote (and its error stream under {@link Stderr#MERGE}). */
    public record Finished(int exitCode, byte @Nullable [] output) implements Outcome {
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Finished(int otherExitCode, byte[] otherOutput) && exitCode == otherExitCode && Arrays.equals(output, otherOutput);
        }

        @Override
        public int hashCode() {
            return 31 * Integer.hashCode(exitCode) + Arrays.hashCode(output);
        }

        @Override
        public String toString() {
            return "Finished[exitCode=" + exitCode + ", output=" + (output == null ? "null" : "<" + output.length + " bytes>") + "]";
        }
    }

    /** The tool was still running at the deadline and was killed. */
    public record TimedOut() implements Outcome {
    }

    /** The tool wrote more than the limit and was killed (or ended with more than it). Partial output is never returned. */
    public record Overflowed() implements Outcome {
    }

    /** An I/O failure with an explicit launch boundary. A started failure cannot be retried as a known non-send. */
    public static final class RunFailure extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;
        @Getter
        private final boolean started;

        private RunFailure(boolean started, IOException cause) {
            super(started ? "Tool I/O failed after launch" : "Tool could not start", cause);
            this.started = started;
        }
    }

    /** A host protocol that exchanges requests and replies while the process stays open. The caller owns its protocol deadline. */
    public static Stdio startStdio(List<String> command, Path directory, Map<String, @Nullable String> environment) throws IOException {
        // a stdio peer gets only the environment it is given, and its error stream is not part of the protocol
        return new Stdio(configure(new ProcessBuilder(command), directory, environment, false, Stderr.DISCARD).start());
    }

    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Stdio implements AutoCloseable {
        private final Process process;

        public InputStream output() {
            return process.getInputStream();
        }

        public OutputStream input() {
            return process.getOutputStream();
        }

        public boolean isAlive() {
            return process.isAlive();
        }

        public int waitFor() throws InterruptedException {
            return process.waitFor();
        }

        /** Ends the process when it still runs, and gives its streams back to the system: nothing is written after it, and nothing new is read. */
        @Override
        public void close() {
            if (process.isAlive()) {
                kill(process);
            }
            release(process.getOutputStream());
            // On a thread of its own: a program the process started can outlive it with the output still open, and Windows then holds the close until a read that waits there ends.
            Thread.ofPlatform().daemon().name("stdio-output-close").start(() -> release(process.getInputStream()));
        }

        private static void release(Closeable stream) {
            try {
                stream.close();
            } catch (IOException ended) {
                // What was still to be written has no reader any more.
                LOG.log(System.Logger.Level.DEBUG, "A stream of an ended process did not close cleanly ({0})", ended.getClass().getSimpleName());
            }
        }
    }

    /**
     * Runs the tool to its end, the deadline or the limit. The scratch of the run is made in {@code home} and removed with the run: a folder the caller owns, in practice the user's
     * home, which the caller takes from its environment ({@code user.home}) because this module reads no property of the JVM itself.
     *
     * @param home the folder the scratch of the run is made in; the run is refused when it is not a folder this process may keep private
     * @param scratchPrefix the start of the name of the scratch folder of the run (the folder is {@code <prefix>-<random>}, and a short-lived {@code <prefix>-owner-} file may be made in {@code home} to learn
     *     the owner of new files); there is no default
     * @throws IOException when the tool cannot be started (not on the path, not executable, no such directory) or its output cannot be read
     * @throws InterruptedException when the calling thread is interrupted; the tool and what it started are killed first
     */
    public static Outcome run(Request request, Path home, String scratchPrefix) throws IOException, InterruptedException {
        ProcessScratch scratch = ProcessScratch.open(Objects.requireNonNull(home, "home"), Objects.requireNonNull(scratchPrefix, "scratchPrefix"));
        return runInternal(request, scratch, new ProcessBuilder(request.command()));
    }

    private static Outcome runInternal(Request request, ProcessScratch scratch, ProcessBuilder launch) throws IOException, InterruptedException {
        Path output;
        try {
            output = scratch.file(".out");
        } catch (IOException failure) {
            discard(scratch.directory());
            throw failure;
        }
        Path input = null;
        Process process = null;
        try {
            ProcessBuilder builder = configure(launch, request.directory(), request.environment(), request.inheritEnvironment(), request.stderr())
                    .redirectOutput(output.toFile());
            if (request.input() != null) {
                input = scratch.file(".in");
                Files.write(input, request.input());
                builder.redirectInput(input.toFile());
            }
            long deadline = System.nanoTime() + request.timeout().toNanos();
            process = builder.start();
            if (request.input() == null) {
                // No input: the tool sees the end of its input at once instead of waiting on a pipe nobody writes.
                process.getOutputStream().close();
            }
            Outcome outcome = await(process, output, request.maxOutputBytes(), deadline);
            if (outcome instanceof Finished finished) {
                return snapshot(output, request.maxOutputBytes(), finished.exitCode());
            }
            return outcome;
        } catch (IOException failure) {
            throw new RunFailure(process != null, failure);
        } finally {
            if (process != null && process.isAlive()) {
                kill(process);
            }
            boolean outputLeft = !output.toFile().delete() && Files.exists(output);
            boolean inputLeft = input != null && !input.toFile().delete() && Files.exists(input);
            if (!scratch.directory().toFile().delete() && Files.exists(scratch.directory())) {
                // deleteOnExit runs in reverse order, so register the directory before its files.
                scratch.directory().toFile().deleteOnExit();
            }
            if (outputLeft) output.toFile().deleteOnExit();
            if (inputLeft) input.toFile().deleteOnExit();
        }
    }

    private static ProcessBuilder configure(ProcessBuilder builder, @Nullable Path directory, Map<String, @Nullable String> environment, boolean inheritEnvironment, Stderr stderr) {
        if (!inheritEnvironment) {
            builder.environment().clear();
        }
        if (directory != null) {
            builder.directory(directory.toFile());
        }
        environment.forEach((name, value) -> {
            if (value == null) {
                builder.environment().remove(name);
            } else {
                try {
                    builder.environment().put(name, value);
                } catch (IllegalArgumentException refused) {
                    // the JDK's message quotes a refused value, so it is neither repeated nor kept as the cause
                    throw new IllegalArgumentException("The system refuses the environment variable " + name + "=<hidden>");
                }
            }
        });
        switch (stderr) {
            case MERGE -> builder.redirectErrorStream(true);
            case DISCARD -> builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            case INHERIT -> builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        return builder;
    }

    /** Waits in short steps so the output size is looked at while the tool runs. A Finished outcome from here carries no output yet: the caller reads the file. */
    private static Outcome await(Process process, Path output, long limit, long deadline) throws IOException, InterruptedException {
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return process.isAlive() ? new TimedOut() : ended(process, output, limit);
            }
            if (process.waitFor(Math.clamp(TimeUnit.NANOSECONDS.toMillis(remaining), 1, POLL_MILLIS), TimeUnit.MILLISECONDS)) {
                return ended(process, output, limit);
            }
            if (Files.size(output) > limit) {
                return new Overflowed();
            }
        }
    }

    private static Outcome ended(Process process, Path output, long limit) throws IOException {
        return Files.size(output) > limit ? new Overflowed() : new Finished(process.exitValue(), new byte[0]);
    }

    /** Freeze the size before reading so a descendant that keeps writing cannot enlarge the returned output indefinitely. */
    private static Outcome snapshot(Path output, long limit, int exitCode) throws IOException {
        long size = Files.size(output);
        if (size > limit) return new Overflowed();
        if (size > Integer.MAX_VALUE) throw new IOException("Tool output is too large to return as a byte array");
        try (InputStream input = Files.newInputStream(output)) {
            return new Finished(exitCode, input.readNBytes((int) size));
        }
    }

    /** The tool and everything it started. Called from a finally block, so an interrupt while waiting is handed back to the caller's thread. */
    private static void kill(Process process) {
        endBelow(process::descendants);
        process.destroyForcibly();
        try {
            process.waitFor(REAP_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException again) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Ends what is listed below a process, and lists again until a look finds nothing new: while the process still runs, what it started after a look (to take the place of a
     * process that was ended, say) is below it for the next look. Once the process is ended a system that gives orphans another parent no longer lists them.
     */
    static void endBelow(Supplier<Stream<ProcessHandle>> descendants) {
        Set<ProcessHandle> ended = new HashSet<>();
        for (int look = 0; look < KILL_LOOKS; look++) {
            List<ProcessHandle> found = descendants.get().filter(ended::add).toList();
            if (found.isEmpty()) {
                return;
            }
            found.forEach(ProcessHandle::destroyForcibly);
        }
    }

    /** A file a grandchild still holds open cannot be deleted on Windows; it is left to the JVM's exit, not forgotten. */
    private static void discard(Path file) {
        if (!file.toFile().delete() && Files.exists(file)) {
            file.toFile().deleteOnExit();
        }
    }
}
