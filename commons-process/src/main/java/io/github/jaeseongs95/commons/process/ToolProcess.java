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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/**
 * Runs OS tools. {@link #run(Request, Path, String, Duration)} captures output in a file with a deadline and an optional output limit. This keeps an inherited
 * output handle from holding up the caller and prevents a full pipe from stopping the tool. A tool that overruns the deadline or limit
 * is killed with everything it started. {@link #startStdio(List, Path, Map, Duration)} provides the streams for a live protocol process, whose caller
 * controls the protocol deadline and owns the process lifetime.
 */
public final class ToolProcess {
    private static final System.Logger LOG = System.getLogger(ToolProcess.class.getName());
    /** The poll step of the wait: how often the output size is looked at and how late a deadline can be noticed. */
    private static final long POLL_MILLIS = 25;

    private ToolProcess() {
    }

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
     *
     * @param command the program and its arguments; must be non-empty with no null elements
     * @param directory optional working directory for the child process
     * @param environment environment overrides; a null value removes an inherited variable, keys must not be null
     * @param input optional bytes sent to standard input
     * @param stderr how the child's standard error stream is handled
     * @param timeout strictly positive execution deadline
     * @param maxOutputBytes non-negative upper bound on captured output bytes
     * @param inheritEnvironment whether the child inherits this process's environment before overrides are applied
     */
    public record Request(List<String> command, @Nullable Path directory, Map<String, @Nullable String> environment, byte @Nullable [] input, Stderr stderr, Duration timeout, long maxOutputBytes,
            boolean inheritEnvironment) {
        /** No output limit. */
        public static final long UNLIMITED = Long.MAX_VALUE;

        /**
         * Creates a request that inherits this process's environment.
         *
         * @param command the program and its arguments
         * @param directory optional working directory
         * @param environment environment overrides
         * @param input optional standard input bytes
         * @param stderr standard error handling mode
         * @param timeout strictly positive deadline
         * @param maxOutputBytes non-negative output byte limit
         */
        public Request(List<String> command, @Nullable Path directory, Map<String, @Nullable String> environment, byte @Nullable [] input, Stderr stderr, Duration timeout, long maxOutputBytes) {
            this(command, directory, environment, input, stderr, timeout, maxOutputBytes, true);
        }

        /**
         * Validates and defensively copies the request fields.
         *
         * @throws NullPointerException when {@code command}, {@code environment}, an environment key, {@code stderr}, or {@code timeout} is null
         * @throws IllegalArgumentException when {@code command} is empty, {@code timeout} is not strictly positive, or {@code maxOutputBytes} is negative
         */
        public Request {
            Objects.requireNonNull(command, "command");
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(stderr, "stderr");
            Objects.requireNonNull(timeout, "timeout");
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
            Map<String, @Nullable String> copy = new LinkedHashMap<>();
            environment.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "environment key"), value));
            // not Map.copyOf, which refuses null values: a null value is how a request removes a variable
            environment = Collections.unmodifiableMap(copy);
            input = input == null ? null : input.clone();
        }

        /**
         * Returns a defensive copy of the input bytes, or {@code null} when no input was provided.
         *
         * @return a copy of the standard input bytes, or {@code null}
         */
        @Override
        public byte @Nullable [] input() {
            return input == null ? null : input.clone();
        }

        /**
         * Creates a request with no directory override, no environment overrides, no input, unlimited output, and inherited environment.
         *
         * @param command the program and its arguments
         * @param stderr standard error handling mode
         * @param timeout strictly positive deadline
         * @return a new request
         */
        public static Request of(List<String> command, Stderr stderr, Duration timeout) {
            return new Request(command, null, Map.of(), null, stderr, timeout, UNLIMITED);
        }

        /**
         * Returns a copy of this request running in {@code newDirectory}.
         *
         * @param newDirectory the working directory, or {@code null} to clear it
         * @return a new request with the updated directory
         */
        public Request inDirectory(@Nullable Path newDirectory) {
            return new Request(command, newDirectory, environment, input, stderr, timeout, maxOutputBytes, inheritEnvironment);
        }

        /**
         * Returns a copy of this request with {@code newEnvironment} overrides.
         *
         * @param newEnvironment environment overrides; keys must not be {@code null}, a {@code null} value removes an inherited variable
         * @return a new request with the updated environment overrides
         * @throws NullPointerException when {@code newEnvironment} or any key is {@code null}
         */
        public Request withEnvironment(Map<String, @Nullable String> newEnvironment) {
            return new Request(command, directory, newEnvironment, input, stderr, timeout, maxOutputBytes, inheritEnvironment);
        }

        /**
         * Returns a copy of this request with standard input set to a copy of {@code newInput}.
         *
         * @param newInput the standard input bytes, or {@code null} for no input
         * @return a new request with the updated standard input
         */
        public Request withInput(byte @Nullable [] newInput) {
            return new Request(command, directory, environment, newInput, stderr, timeout, maxOutputBytes, inheritEnvironment);
        }

        /**
         * Returns a copy of this request with output limited to {@code bytes}.
         *
         * @param bytes non-negative byte limit
         * @return a new request with the updated output limit
         */
        public Request limitedTo(long bytes) {
            return new Request(command, directory, environment, input, stderr, timeout, bytes, inheritEnvironment);
        }

        /**
         * Returns a copy of this request that starts with an empty environment instead of inheriting this process's variables.
         *
         * @return a new request with {@code inheritEnvironment} set to {@code false}
         */
        public Request withoutInheritedEnvironment() {
            return new Request(command, directory, environment, input, stderr, timeout, maxOutputBytes, false);
        }

        @Override
        public boolean equals(@Nullable Object other) {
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

    /**
     * The tool ended by itself, with any exit code; {@code output} is all it wrote (and its error stream under {@link Stderr#MERGE}).
     *
     * @param exitCode the exit status returned by the tool
     * @param output the captured output bytes; never null
     */
    public record Finished(int exitCode, byte[] output) implements Outcome {
        /**
         * Validates and defensively copies {@code output}.
         *
         * @throws NullPointerException when {@code output} is null
         */
        public Finished {
            Objects.requireNonNull(output, "output");
            output = output.clone();
        }

        /**
         * Returns a defensive copy of the captured output bytes.
         *
         * @return a copy of the output bytes
         */
        @Override
        public byte[] output() {
            return output.clone();
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return this == other || other instanceof Finished(int otherExitCode, byte[] otherOutput) && exitCode == otherExitCode && Arrays.equals(output, otherOutput);
        }

        @Override
        public int hashCode() {
            return 31 * Integer.hashCode(exitCode) + Arrays.hashCode(output);
        }

        @Override
        public String toString() {
            return "Finished[exitCode=" + exitCode + ", output=<" + output.length + " bytes>]";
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
        /** Whether the failure occurred after the child process had launched. */
        private final boolean started;

        private RunFailure(boolean started, IOException cause) {
            super(started ? "Tool I/O failed after launch" : "Tool could not start", cause);
            this.started = started;
        }

        /**
         * Returns whether the failure occurred after the child process had launched.
         *
         * @return {@code true} if the child process had already started
         */
        public boolean started() {
            return started;
        }
    }

    /**
     * Starts a protocol process that exchanges requests and replies over standard I/O while it stays open. The caller owns its protocol deadline.
     *
     * @param command the program and its arguments; must be non-empty
     * @param directory the working directory
     * @param environment the complete environment given to the child; keys must not be null
     * @param killGrace maximum time {@link Stdio#close()} waits for the process tree to exit; must not be negative
     * @return a handle to the started process and its standard streams
     * @throws IOException when the process cannot be started
     * @throws NullPointerException when any argument or environment key is null
     * @throws IllegalArgumentException when {@code command} is empty, {@code killGrace} is negative, or an environment variable is rejected by the OS
     */
    public static Stdio startStdio(List<String> command, Path directory, Map<String, @Nullable String> environment, Duration killGrace) throws IOException {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(environment, "environment");
        requireKillGrace(killGrace);
        if (command.isEmpty()) {
            throw new IllegalArgumentException("A command needs a program.");
        }
        List<String> copiedCommand = List.copyOf(command);
        Map<String, @Nullable String> copiedEnvironment = new LinkedHashMap<>();
        environment.forEach((key, value) -> copiedEnvironment.put(Objects.requireNonNull(key, "environment key"), value));
        // a stdio peer gets only the environment it is given, and its error stream is not part of the protocol
        return new Stdio(configure(new ProcessBuilder(copiedCommand), directory, copiedEnvironment, false, Stderr.DISCARD).start(), killGrace);
    }

    /** Live standard-I/O session with a child process started by {@link ToolProcess#startStdio(List, Path, Map, Duration)}. */
    public static final class Stdio implements AutoCloseable {
        private final Process process;
        private final Duration killGrace;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Stdio(Process process, Duration killGrace) {
            this.process = process;
            this.killGrace = killGrace;
        }

        /**
         * The child's standard output stream.
         *
         * @return the process's input stream
         */
        public InputStream output() {
            return process.getInputStream();
        }

        /**
         * The child's standard input stream.
         *
         * @return the process's output stream
         */
        public OutputStream input() {
            return process.getOutputStream();
        }

        /**
         * Whether the child process is still running.
         *
         * @return {@code true} if the process is alive
         */
        public boolean isAlive() {
            return process.isAlive();
        }

        /**
         * Waits for the child process to terminate and returns its exit code.
         *
         * @return the exit code of the process
         * @throws InterruptedException when the waiting thread is interrupted
         */
        public int waitFor() throws InterruptedException {
            return process.waitFor();
        }

        /** Ends the process tree and gives its streams back to the system: nothing is written after it, and nothing new is read. Calls after the first are no-ops. */
        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            ProcessTree.of(process).kill(killGrace);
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
     * @param request the command, environment, input, stderr mode, deadline, and output limit
     * @param home the folder the scratch of the run is made in; the run is refused when it is not a folder this process may keep private
     * @param scratchPrefix the start of the name of the scratch folder of the run (the folder is {@code <prefix>-<random>}, and a short-lived {@code <prefix>-owner-} file may be made in {@code home} to learn
     *     the owner of new files); there is no default
     * @param killGrace maximum time to wait when terminating the process tree on timeout, overflow, interruption, or error; must not be negative
     * @return the outcome of the run ({@link Finished}, {@link TimedOut}, or {@link Overflowed})
     * @throws RunFailure when preparing scratch files, launching the tool, or reading its output fails (with {@link RunFailure#started()} distinguishing pre-launch and post-launch failures)
     * @throws IOException when an I/O error occurs
     * @throws InterruptedException when the calling thread is interrupted; the tool and what it started are killed first
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code scratchPrefix} is invalid or {@code killGrace} is negative
     */
    public static Outcome run(Request request, Path home, String scratchPrefix, Duration killGrace) throws IOException, InterruptedException {
        Objects.requireNonNull(request, "request");
        requireKillGrace(killGrace);
        Objects.requireNonNull(home, "home");
        Objects.requireNonNull(scratchPrefix, "scratchPrefix");
        ProcessScratch scratch;
        try {
            scratch = ProcessScratch.open(home, scratchPrefix);
        } catch (IOException failure) {
            throw new RunFailure(false, failure);
        }
        return runInternal(request, scratch, new ProcessBuilder(request.command()), killGrace);
    }

    private static void requireKillGrace(Duration killGrace) {
        Objects.requireNonNull(killGrace, "killGrace");
        if (killGrace.isNegative()) {
            throw new IllegalArgumentException("Kill grace is not negative: " + killGrace);
        }
    }

    private static Outcome runInternal(Request request, ProcessScratch scratch, ProcessBuilder launch, Duration killGrace) throws IOException, InterruptedException {
        Path output;
        try {
            output = scratch.file(".out");
        } catch (IOException failure) {
            deleteQuietly(scratch.directory());
            throw new RunFailure(false, failure);
        }
        Path input = null;
        Process process = null;
        boolean killTree = true;
        try {
            ProcessBuilder builder = configure(launch, request.directory(), request.environment(), request.inheritEnvironment(), request.stderr())
                    .redirectOutput(output.toFile());
            byte[] inputBytes = request.input();
            if (inputBytes != null) {
                input = scratch.file(".in");
                Files.write(input, inputBytes);
                builder.redirectInput(input.toFile());
            }
            long deadline = System.nanoTime() + TimeUnit.NANOSECONDS.convert(request.timeout());
            process = builder.start();
            if (inputBytes == null) {
                // No input: the tool sees the end of its input at once instead of waiting on a pipe nobody writes.
                process.getOutputStream().close();
            }
            Outcome outcome = await(process, output, request.maxOutputBytes(), deadline);
            if (outcome instanceof Finished finished) {
                Outcome snapped = snapshot(output, request.maxOutputBytes(), finished.exitCode());
                if (snapped instanceof Finished) {
                    killTree = false;
                }
                return snapped;
            }
            return outcome;
        } catch (IOException failure) {
            throw new RunFailure(process != null, failure);
        } finally {
            if (process != null && (killTree || process.isAlive())) {
                ProcessTree.of(process).kill(killGrace);
            }
            deleteQuietly(output);
            if (input != null) {
                deleteQuietly(input);
            }
            deleteQuietly(scratch.directory());
        }
    }

    private static ProcessBuilder configure(ProcessBuilder builder, @Nullable Path directory, Map<String, @Nullable String> environment, boolean inheritEnvironment, Stderr stderr) {
        Map<String, String> target = builder.environment();
        if (!inheritEnvironment) {
            target.clear();
        }
        if (directory != null) {
            builder.directory(directory.toFile());
        }
        boolean ignoreCase = EnvironmentNames.hostIgnoresCase();
        environment.forEach((name, value) -> {
            if (ignoreCase) {
                target.keySet().removeIf(existing -> existing.equalsIgnoreCase(name));
            } else {
                target.remove(name);
            }
            if (value != null) {
                try {
                    target.put(name, value);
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

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException left) {
            LOG.log(System.Logger.Level.DEBUG, "A scratch entry could not be deleted ({0})", left.getClass().getSimpleName());
        }
    }
}
