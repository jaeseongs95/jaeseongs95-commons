// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serial;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * Runs OS tools. {@link #run(Command)} runs a tool to its end, deadline or output limit. Its pipes are read without ever making a read that can wait, so a process that the tool
 * started and left holding them does not hold up the caller, and a full pipe never stops the tool. A tool that overruns its deadline or limit is ended with everything it
 * started ({@link ProcessTree}). Input bytes go to the tool through a pipe and are never written to disk. {@link #start(Command)} keeps the pipes open for a live protocol
 * process, whose caller controls the protocol deadline and owns the process lifetime.
 *
 * <p>The standard {@link ProcessBuilder} and {@link Process} are not enough on their own: they end no process tree, bound no output, and a read of a pipe that a left-over
 * process holds open never returns.
 */
public final class ToolProcess {
    /** The step of the wait: how late a deadline or an output limit can be noticed. */
    private static final long POLL_MILLIS = 10;

    private ToolProcess() {
    }

    /**
     * What to run. Command arguments are visible in the operating system's process list and included in {@link #toString()}, so secrets belong in the environment or the input
     * rather than the arguments; the text of a command shows neither.
     *
     * @param command the program and its arguments; non-empty, the program not blank, with no null element and no NUL character
     * @param directory the working directory of the child, or {@code null} for this process's
     * @param environment what the child's environment is made of
     * @param stdin what the child reads from standard input
     * @param stdout what happens to its standard output
     * @param stderr what happens to its error output
     * @param timeout strictly positive execution deadline
     * @param grace the time the processes are given to end by themselves when they are ended; zero to kill them at once
     * @param endWait strictly positive: how long the end of a killed process and the rest of the output of a command are waited for
     * @param leftovers when what the tool started is ended
     */
    public record Command(List<String> command, @Nullable Path directory, Environment environment, Stdin stdin, Capture stdout, Capture stderr, Duration timeout, Duration grace,
            Duration endWait, Leftovers leftovers) {
        /**
         * Validates and copies.
         *
         * @throws NullPointerException when a component other than {@code directory} is null
         * @throws IllegalArgumentException when {@code command} is empty, its program is blank or a word of it holds a NUL character, {@code timeout} or {@code endWait} is not
         *     strictly positive, {@code grace} is negative, {@code stdout} is {@link Capture#mergedIntoStdout()}, or both outputs go to one file
         */
        public Command {
            command = List.copyOf(command);
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(stdin, "stdin");
            Objects.requireNonNull(stdout, "stdout");
            Objects.requireNonNull(stderr, "stderr");
            Objects.requireNonNull(timeout, "timeout");
            Objects.requireNonNull(grace, "grace");
            Objects.requireNonNull(endWait, "endWait");
            Objects.requireNonNull(leftovers, "leftovers");
            if (command.isEmpty()) {
                throw new IllegalArgumentException("A command needs a program.");
            }
            if (command.getFirst().isBlank()) {
                throw new IllegalArgumentException("The program of a command is not blank.");
            }
            // the word is not repeated: an argument may be private
            if (command.stream().anyMatch(word -> word.indexOf('\0') >= 0)) {
                throw new IllegalArgumentException("A command holds no NUL character.");
            }
            if (timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("A command needs a deadline: " + timeout);
            }
            if (grace.isNegative()) {
                throw new IllegalArgumentException("The grace is not negative: " + grace);
            }
            if (endWait.isNegative() || endWait.isZero()) {
                throw new IllegalArgumentException("A command needs a wait: " + endWait);
            }
            if (stdout instanceof Capture.Merged) {
                throw new IllegalArgumentException("Only the error output can be merged into the output.");
            }
            if (stdout instanceof Capture.ToFile(Path output) && stderr instanceof Capture.ToFile(Path error) && output.equals(error)) {
                throw new IllegalArgumentException("Two outputs in one file overwrite each other; merge the error output into the output.");
            }
        }

        /**
         * A command that inherits this process's environment, reads no input, has its outputs dropped, runs in this process's directory and has what it started ended only
         * when it is ended itself.
         *
         * @param command the program and its arguments
         * @param timeout strictly positive deadline
         * @param grace the time processes are given to end by themselves
         * @param endWait how long the end of a killed process and the rest of the output are waited for
         * @return a new command
         */
        public static Command of(List<String> command, Duration timeout, Duration grace, Duration endWait) {
            return new Command(command, null, Environment.inherited(), Stdin.none(), Capture.discard(), Capture.discard(), timeout, grace, endWait, Leftovers.END_ON_TIMEOUT);
        }

        /**
         * A copy in {@code newDirectory}.
         *
         * @param newDirectory the working directory, or {@code null}
         * @return a new command
         */
        public Command inDirectory(@Nullable Path newDirectory) {
            return new Command(command, newDirectory, environment, stdin, stdout, stderr, timeout, grace, endWait, leftovers);
        }

        /**
         * A copy with {@code newEnvironment}.
         *
         * @param newEnvironment the environment
         * @return a new command
         */
        public Command withEnvironment(Environment newEnvironment) {
            return new Command(command, directory, newEnvironment, stdin, stdout, stderr, timeout, grace, endWait, leftovers);
        }

        /**
         * A copy reading {@code newStdin}.
         *
         * @param newStdin the input
         * @return a new command
         */
        public Command withStdin(Stdin newStdin) {
            return new Command(command, directory, environment, newStdin, stdout, stderr, timeout, grace, endWait, leftovers);
        }

        /**
         * A copy with these outputs.
         *
         * @param newStdout what happens to the standard output
         * @param newStderr what happens to the error output
         * @return a new command
         */
        public Command withOutput(Capture newStdout, Capture newStderr) {
            return new Command(command, directory, environment, stdin, newStdout, newStderr, timeout, grace, endWait, leftovers);
        }

        /**
         * A copy with {@code newLeftovers}.
         *
         * @param newLeftovers when what the tool started is ended
         * @return a new command
         */
        public Command withLeftovers(Leftovers newLeftovers) {
            return new Command(command, directory, environment, stdin, stdout, stderr, timeout, grace, endWait, newLeftovers);
        }
    }

    /**
     * What the environment of a child is made of: this process's or nothing, without the variables {@code remove} takes, with the variables of {@code set} put over. A variable
     * of {@code set} replaces the inherited one of the same name by the host's rule for names ({@link EnvironmentNames#hostIgnoresCase()}). The values may be secrets, so the
     * text of an environment shows only names.
     *
     * @param inherit whether the child starts from this process's environment
     * @param remove takes the names of inherited variables that the child does not get
     * @param set variables put over what is left; on a host whose names ignore case, no two of them differ in case only
     */
    public record Environment(boolean inherit, Predicate<String> remove, Map<String, String> set) {
        /**
         * Validates and copies.
         *
         * @throws NullPointerException when {@code remove}, {@code set} or a name or value of {@code set} is null
         * @throws IllegalArgumentException when names of {@code set} differ in case only and the host takes them for one variable, which leaves the value to chance
         */
        public Environment {
            Objects.requireNonNull(remove, "remove");
            Map<String, String> copy = new LinkedHashMap<>();
            set.forEach((name, value) -> copy.put(Objects.requireNonNull(name, "environment name"), Objects.requireNonNull(value, "environment value")));
            set = Collections.unmodifiableMap(copy);
            if (EnvironmentNames.hostIgnoresCase()) {
                Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                for (String name : set.keySet()) {
                    if (!names.add(name)) {
                        throw new IllegalArgumentException("The environment variable " + name + " is given twice in different case.");
                    }
                }
            }
        }

        /**
         * This process's environment.
         *
         * @return the environment
         */
        public static Environment inherited() {
            return new Environment(true, _ -> false, Map.of());
        }

        /**
         * No variables.
         *
         * @return the environment
         */
        public static Environment empty() {
            return new Environment(false, _ -> false, Map.of());
        }

        /**
         * A copy that also removes the inherited variables whose name {@code names} takes.
         *
         * @param names takes the names to remove
         * @return a new environment
         */
        public Environment removing(Predicate<String> names) {
            Objects.requireNonNull(names, "names");
            return new Environment(inherit, remove.or(names), set);
        }

        /**
         * A copy that also removes the inherited variable {@code name}, found by the host's rule for names.
         *
         * @param name the name
         * @return a new environment
         */
        public Environment without(String name) {
            Objects.requireNonNull(name, "name");
            return removing(existing -> EnvironmentNames.hostIgnoresCase() ? existing.equalsIgnoreCase(name) : existing.equals(name));
        }

        /**
         * A copy that also removes the inherited variables whose name begins with one of {@code prefixes}, whatever the letter case on every system.
         *
         * @param prefixes the beginnings of the names to remove, such as {@link EnvironmentNames#CODE_INJECTION}
         * @return a new environment
         * @throws NullPointerException when {@code prefixes} or a prefix is null
         * @throws IllegalArgumentException when a prefix is blank, which would name every variable or none
         */
        public Environment removingPrefixes(Set<String> prefixes) {
            Set<String> copy = Set.copyOf(prefixes);
            if (copy.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("A prefix of variable names is not blank.");
            }
            return removing(name -> copy.stream().anyMatch(prefix -> name.regionMatches(true, 0, prefix, 0, prefix.length())));
        }

        /**
         * A copy that puts {@code variables} over what is set already. On a host whose names ignore case, a variable also replaces one set before under another spelling.
         *
         * @param variables the variables
         * @return a new environment
         * @throws IllegalArgumentException when names of {@code variables} differ in case only and the host takes them for one variable
         */
        public Environment setting(Map<String, String> variables) {
            Map<String, String> all = new LinkedHashMap<>(set);
            if (EnvironmentNames.hostIgnoresCase()) {
                all.keySet().removeIf(old -> variables.keySet().stream().anyMatch(old::equalsIgnoreCase));
            }
            all.putAll(variables);
            return new Environment(inherit, remove, all);
        }

        @Override
        public String toString() {
            return "Environment[inherit=" + inherit + ", set=" + set.keySet().stream().map(name -> name + "=<hidden>").collect(Collectors.joining(", ", "{", "}")) + "]";
        }
    }

    /** What a child reads from standard input. */
    public sealed interface Stdin {
        /**
         * Nothing: the child sees the end of its input at once.
         *
         * @return the input
         */
        static Stdin none() {
            return new NoInput();
        }

        /**
         * These bytes, through a pipe and never through a file. A child that ends or closes its input without reading them all is no failure.
         *
         * @param bytes the input
         * @return the input
         */
        static Stdin bytes(byte[] bytes) {
            return new Bytes(bytes);
        }

        /**
         * A file of the caller, which is read as it is.
         *
         * @param file the file
         * @return the input
         */
        static Stdin file(Path file) {
            return new FromFile(file);
        }

        /** No input. */
        record NoInput() implements Stdin {
        }

        /**
         * Bytes given through a pipe.
         *
         * @param content the bytes
         */
        record Bytes(byte[] content) implements Stdin {
            /**
             * Copies the bytes.
             *
             * @throws NullPointerException when {@code content} is null
             */
            public Bytes {
                content = content.clone();
            }

            /**
             * A copy of the bytes.
             *
             * @return the bytes
             */
            @Override
            public byte[] content() {
                return content.clone();
            }

            @Override
            public boolean equals(@Nullable Object other) {
                return other instanceof Bytes(byte[] otherContent) && Arrays.equals(content, otherContent);
            }

            @Override
            public int hashCode() {
                return Arrays.hashCode(content);
            }

            @Override
            public String toString() {
                return "Bytes[<" + content.length + " bytes>]";
            }
        }

        /**
         * A file as the input.
         *
         * @param file the file
         */
        record FromFile(Path file) implements Stdin {
            /**
             * Validates the file.
             *
             * @throws NullPointerException when {@code file} is null
             */
            public FromFile {
                Objects.requireNonNull(file, "file");
            }
        }
    }

    /** What happens past the limit of a captured output. */
    public enum Overflow {
        /** The tool is ended with what it started, and none of the stream is returned ({@link Result#overflowed()}). */
        FAIL,
        /** The first bytes are kept and the rest is read and dropped, so the tool is not stopped. */
        KEEP_HEAD
    }

    /** What happens to one output of the child. */
    public sealed interface Capture {
        /**
         * Dropped.
         *
         * @return the capture
         */
        static Capture discard() {
            return new Discard();
        }

        /**
         * This process's own stream.
         *
         * @return the capture
         */
        static Capture inherit() {
            return new Inherit();
        }

        /**
         * For the error output only: into the output, in the order the tool wrote it.
         *
         * @return the capture
         */
        static Capture mergedIntoStdout() {
            return new Merged();
        }

        /**
         * Into a file, which is replaced, without a limit. The output may hold secrets, so the file is its owner's alone before the tool writes to it: a new file is made so, a file that
         * only its owner may use is written over, and one that is open to others (or belongs to another account, or is a link to a file) is removed and made anew, owner-only. A device
         * or a pipe is written to as it is. A run fails before the tool starts where the file cannot be made private.
         *
         * @param file the file
         * @return the capture
         */
        static Capture file(Path file) {
            return new ToFile(file);
        }

        /**
         * Into memory, at most {@code max} bytes.
         *
         * @param max the limit, not negative; {@link Integer#MAX_VALUE} is no limit. What was cut to it is marked ({@link Captured#truncated()})
         * @param overflow what happens past it
         * @return the capture
         */
        static Capture bytes(int max, Overflow overflow) {
            return new InMemory(max, overflow);
        }

        /** Dropped. */
        record Discard() implements Capture {
        }

        /** This process's own stream. */
        record Inherit() implements Capture {
        }

        /** Into the output. */
        record Merged() implements Capture {
        }

        /**
         * Into a file.
         *
         * @param file the file
         */
        record ToFile(Path file) implements Capture {
            /**
             * Validates the file.
             *
             * @throws NullPointerException when {@code file} is null
             */
            public ToFile {
                Objects.requireNonNull(file, "file");
            }
        }

        /**
         * Into memory.
         *
         * @param max the limit
         * @param overflow what happens past it
         */
        record InMemory(int max, Overflow overflow) implements Capture {
            /**
             * Validates the limit.
             *
             * @throws IllegalArgumentException when {@code max} is negative
             * @throws NullPointerException when {@code overflow} is null
             */
            public InMemory {
                Objects.requireNonNull(overflow, "overflow");
                if (max < 0) {
                    throw new IllegalArgumentException("The output limit is not negative: " + max);
                }
            }
        }
    }

    /** When what the tool started is ended. */
    public enum Leftovers {
        /** Always, also after a tool that ended by itself, where the system still names what it started. */
        END_ALWAYS,
        /** When the tool is ended: at its deadline, at an output limit, and when the run fails or is interrupted. */
        END_ON_TIMEOUT
    }

    /**
     * What was captured of one output.
     *
     * @param bytes the bytes; empty when the output was not captured in memory
     * @param truncated whether the tool wrote more than was kept
     */
    public record Captured(byte[] bytes, boolean truncated) {
        /**
         * Copies the bytes.
         *
         * @throws NullPointerException when {@code bytes} is null
         */
        public Captured {
            bytes = bytes.clone();
        }

        /**
         * A copy of the bytes.
         *
         * @return the bytes
         */
        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Captured(byte[] otherBytes, boolean otherTruncated) && truncated == otherTruncated && Arrays.equals(bytes, otherBytes);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(bytes) + Boolean.hashCode(truncated);
        }

        @Override
        public String toString() {
            return "Captured[bytes=<" + bytes.length + " bytes>, truncated=" + truncated + "]";
        }
    }

    /**
     * How a run ended.
     *
     * @param exitCode the exit status of a tool that ended by itself; empty after a timeout or a {@link Overflow#FAIL} overflow
     * @param stdout what was captured of the standard output
     * @param stderr what was captured of the error output
     * @param timedOut whether the tool was still running at its deadline
     * @param overflowed whether an output captured with {@link Overflow#FAIL} went past its limit
     * @param inputDelivered whether all of {@link Stdin#bytes} was written into the pipe and the pipe closed, which is also so for input that fits the buffer of the pipe although
     *     the tool never read it; {@code true} for no input and for a file as the input
     * @param survivors the processes that were to be ended and are still running
     */
    public record Result(OptionalInt exitCode, Captured stdout, Captured stderr, boolean timedOut, boolean overflowed, boolean inputDelivered,
            List<ProcessHandle> survivors) {
        /**
         * Validates and copies.
         *
         * @throws NullPointerException when a component is null
         */
        public Result {
            Objects.requireNonNull(exitCode, "exitCode");
            Objects.requireNonNull(stdout, "stdout");
            Objects.requireNonNull(stderr, "stderr");
            survivors = List.copyOf(survivors);
        }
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
     * Runs the tool to its end, deadline or limit. The call returns within the deadline, the grace and the waits of the command, whatever the processes the tool started do. Input
     * bytes are written by a virtual thread of their own; a process that keeps the input open and does not read it holds that thread until it ends, and never the caller. Input that
     * did not reach the tool (it ended or closed its input first) is no failure of the run: it is logged at debug level and {@link Result#inputDelivered()} is false. A run that
     * fails or is interrupted ends the tool and what it started; processes that are then still running are logged as a warning, and a failure of that clean-up is suppressed in the
     * failure of the run.
     *
     * @param command what to run
     * @return how the run ended
     * @throws RunFailure when the tool cannot be launched, its output cannot be read, or the input of a tool that reads none cannot be closed ({@link RunFailure#started()} tells
     *     which); a second output that could not be read is suppressed in the cause
     * @throws IOException as declared; every I/O failure of a run is a {@link RunFailure}
     * @throws InterruptedException when the calling thread is interrupted; the tool and what it started are killed first
     * @throws NullPointerException when {@code command} is null
     * @throws IllegalArgumentException when the system refuses an environment variable
     */
    public static Result run(Command command) throws IOException, InterruptedException {
        return run(command, Thread.ofVirtual().factory());
    }

    /**
     * As {@link #run(Command)}, with the threads that read the captured outputs. A thread that cannot be started ends the tool like every other failure.
     *
     * @param command what to run
     * @param readers makes the threads that read the outputs
     * @return how the run ended
     * @throws IOException as {@link #run(Command)}
     * @throws InterruptedException as {@link #run(Command)}
     */
    public static Result run(Command command, ThreadFactory readers) throws IOException, InterruptedException {
        return run(command, readers, UnaryOperator.identity());
    }

    /** Starts the process of a builder; {@link ProcessBuilder#start()}. */
    @FunctionalInterface
    interface Launcher {
        Process start(ProcessBuilder builder) throws IOException;
    }

    /** As {@link #run(Command, ThreadFactory)}; {@code pipes} stands between each captured pipe and its reader. */
    static Result run(Command command, ThreadFactory readers, UnaryOperator<InputStream> pipes) throws IOException, InterruptedException {
        return run(command, readers, pipes, ProcessBuilder::start);
    }

    /** As {@link #run(Command, ThreadFactory, UnaryOperator)}, with what starts the process. */
    static Result run(Command command, ThreadFactory readers, UnaryOperator<InputStream> pipes, Launcher launcher) throws IOException, InterruptedException {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(readers, "readers");
        ProcessBuilder builder;
        try {
            builder = builder(command);
        } catch (IOException failure) {
            throw new RunFailure(false, failure);
        }
        switch (command.stdin()) {
            case Stdin.FromFile(Path file) -> builder.redirectInput(file.toFile());
            case Stdin.NoInput _, Stdin.Bytes _ -> {
            }
        }
        long timeout = TimeUnit.NANOSECONDS.convert(command.timeout());
        Process process;
        try {
            process = launcher.start(builder);
        } catch (IOException failure) {
            throw new RunFailure(false, failure);
        }
        long deadline = System.nanoTime() + timeout;
        ProcessTree tree = ProcessTree.of(process);
        List<Collector> collectors = new ArrayList<>(2);
        boolean fed = false;
        try {
            Collector stdout = Collector.of(command.stdout(), command.stdout() instanceof Capture.InMemory ? pipes.apply(process.getInputStream()) : null, readers, "tool-stdout");
            if (stdout != null) {
                collectors.add(stdout);
            }
            Collector stderr = Collector.of(command.stderr(), command.stderr() instanceof Capture.InMemory ? pipes.apply(process.getErrorStream()) : null, readers, "tool-stderr");
            if (stderr != null) {
                collectors.add(stderr);
            }
            collectors.forEach(collector -> collector.reader.start());
            Input input = feed(process, command.stdin());
            fed = true;
            boolean exited = false;
            boolean overflowed = false;
            boolean timedOut = false;
            while (!exited && !overflowed && !timedOut) {
                long left = deadline - System.nanoTime();
                exited = process.waitFor(Math.clamp(TimeUnit.NANOSECONDS.toMillis(left), 0, POLL_MILLIS), TimeUnit.MILLISECONDS);
                overflowed = collectors.stream().anyMatch(Collector::failed);
                timedOut = !exited && left <= 0;
            }
            List<ProcessHandle> survivors = List.of();
            boolean ended = !exited || overflowed || command.leftovers() == Leftovers.END_ALWAYS;
            if (ended) {
                survivors = tree.end(command.grace(), command.endWait());
            }
            finish(collectors, command.endWait());
            // the output can be past its limit only once it was all read, and a tool that ended by itself may have left what it started
            overflowed = collectors.stream().anyMatch(Collector::failed);
            if (overflowed && !ended) {
                survivors = tree.end(command.grace(), command.endWait());
            }
            if (!overflowed && !timedOut) {
                requireRead(collectors);
            }
            return new Result(timedOut || overflowed ? OptionalInt.empty() : OptionalInt.of(process.exitValue()),
                    captured(stdout), captured(stderr), timedOut, overflowed, input.delivered(command.endWait()), survivors);
        } catch (Throwable failure) {
            abandon(process, tree, collectors, command.endWait(), fed, failure);
            throw failure;
        }
    }

    private static void requireRead(List<Collector> collectors) throws RunFailure {
        List<IOException> failures = collectors.stream().flatMap(collector -> Stream.ofNullable(collector.reader.failure())).toList();
        if (failures.isEmpty()) {
            return;
        }
        IOException first = failures.getFirst();
        failures.stream().skip(1).forEach(first::addSuppressed);
        throw new RunFailure(true, first);
    }

    /** Ends what a run that failed or was interrupted has started. Nothing that goes wrong here takes the place of {@code failure}. */
    private static void abandon(Process process, ProcessTree tree, List<Collector> collectors, Duration wait, boolean fed, Throwable failure) {
        try {
            // an interrupt or a failure ends the grace: nothing is waited for before the kill
            List<ProcessHandle> survivors = tree.end(Duration.ZERO, wait);
            if (!survivors.isEmpty()) {
                log().log(System.Logger.Level.WARNING, "Processes of a failed run are still running: {0}", ProcessTree.describe(survivors));
            }
        } catch (RuntimeException | Error notEnded) {
            failure.addSuppressed(notEnded);
        }
        try {
            finish(collectors, wait);
            // once the input was handed to its writer, the writer alone touches the stream
            if (!fed) {
                Stdio.release(process.getOutputStream());
            }
        } catch (RuntimeException | Error notReleased) {
            failure.addSuppressed(notReleased);
        }
    }

    private static Captured captured(@Nullable Collector collector) {
        return collector == null ? new Captured(new byte[0], false) : collector.captured();
    }

    /** Lets the readers take what is in the pipes and ends them, within two waits. */
    private static void finish(List<Collector> collectors, Duration wait) {
        PipeReader[] readers = collectors.stream().map(collector -> collector.reader).toArray(PipeReader[]::new);
        for (PipeReader reader : readers) {
            reader.discardUnstarted();
            reader.drain();
        }
        PipeReader.await(wait, readers);
        for (PipeReader reader : readers) {
            reader.release();
        }
        PipeReader.await(wait, readers);
    }

    /** The input of a run on its way: the thread that writes it, if one does, and whether all of it was written. */
    private record Input(@Nullable Thread writer, AtomicBoolean complete) {
        /** Waits at most {@code wait} for the writer, which a process that holds the pipe and does not read it can keep writing. */
        boolean delivered(Duration wait) throws InterruptedException {
            if (writer != null) {
                writer.join(wait);
            }
            return complete.get();
        }
    }

    /** Gives the child its input. The write is on a thread of its own, which a process that does not read the pipe can hold; the caller is never held. */
    private static Input feed(Process process, Stdin stdin) throws RunFailure {
        return switch (stdin) {
            case Stdin.NoInput _ -> {
                try {
                    process.getOutputStream().close();
                } catch (IOException open) {
                    // a tool that does not see the end of its input would run to its deadline
                    throw new RunFailure(true, open);
                }
                yield new Input(null, new AtomicBoolean(true));
            }
            case Stdin.FromFile _ -> new Input(null, new AtomicBoolean(true));
            case Stdin.Bytes bytes -> {
                byte[] content = bytes.content();
                AtomicBoolean complete = new AtomicBoolean();
                Thread writer = Thread.ofVirtual().name("tool-stdin").start(() -> {
                    try {
                        try (OutputStream input = process.getOutputStream()) {
                            input.write(content);
                        }
                        complete.set(true);
                    } catch (IOException undelivered) {
                        // the tool ended or closed its input before it had it all, which is its own choice: how the run ended is told by the tool's exit
                        log().log(System.Logger.Level.DEBUG, "The input of a command was not delivered to its end ({0})", undelivered.getClass().getSimpleName());
                    } finally {
                        Arrays.fill(content, (byte) 0);
                    }
                });
                yield new Input(writer, complete);
            }
        };
    }

    /** The captured part of one pipe. */
    private static final class Collector {
        private final Capture.InMemory limit;
        private final ByteArrayOutputStream kept = new ByteArrayOutputStream();
        private volatile boolean truncated;
        private final PipeReader reader;

        private Collector(Capture.InMemory limit, InputStream source, ThreadFactory readers, String name) {
            this.limit = limit;
            this.reader = new PipeReader(readers, name, source, this::accept, () -> {
            });
        }

        static @Nullable Collector of(Capture capture, @Nullable InputStream source, ThreadFactory readers, String name) {
            return capture instanceof Capture.InMemory memory && source != null ? new Collector(memory, source, readers, name) : null;
        }

        private synchronized void accept(byte[] data, int length) {
            int keep = Math.min(length, limit.max() - kept.size());
            kept.write(data, 0, keep);
            if (keep < length) {
                truncated = true;
            }
        }

        boolean failed() {
            return truncated && limit.overflow() == Overflow.FAIL;
        }

        synchronized Captured captured() {
            return new Captured(failed() ? new byte[0] : kept.toByteArray(), truncated);
        }
    }

    private static ProcessBuilder builder(Command command) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command.command());
        if (command.directory() != null) {
            builder.directory(command.directory().toFile());
        }
        environment(builder.environment(), command.environment());
        switch (command.stdout()) {
            case Capture.Discard _ -> builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            case Capture.Inherit _ -> builder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            case Capture.ToFile(Path file) -> {
                OutputFiles.prepare(file);
                builder.redirectOutput(file.toFile());
            }
            case Capture.InMemory _, Capture.Merged _ -> builder.redirectOutput(ProcessBuilder.Redirect.PIPE);
        }
        switch (command.stderr()) {
            case Capture.Discard _ -> builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            case Capture.Inherit _ -> builder.redirectError(ProcessBuilder.Redirect.INHERIT);
            case Capture.ToFile(Path file) -> {
                OutputFiles.prepare(file);
                builder.redirectError(file.toFile());
            }
            case Capture.InMemory _ -> builder.redirectError(ProcessBuilder.Redirect.PIPE);
            case Capture.Merged _ -> builder.redirectErrorStream(true);
        }
        return builder;
    }

    private static void environment(Map<String, String> target, Environment environment) {
        if (environment.inherit()) {
            target.keySet().removeIf(environment.remove());
        } else {
            target.clear();
        }
        boolean ignoreCase = EnvironmentNames.hostIgnoresCase();
        environment.set().forEach((name, value) -> {
            if (ignoreCase) {
                target.keySet().removeIf(existing -> existing.equalsIgnoreCase(name));
            } else {
                target.remove(name);
            }
            try {
                target.put(name, value);
            } catch (IllegalArgumentException refused) {
                // the JDK's message quotes a refused value, so it is neither repeated nor kept as the cause
                throw new IllegalArgumentException("The system refuses the environment variable " + name + "=<hidden>");
            }
        });
    }

    /**
     * Starts a protocol process that exchanges requests and replies over standard I/O while it stays open. The caller owns its protocol deadline, so the timeout and the
     * leftovers of the command are not used; its grace and end wait are those of {@link Stdio#close()}.
     *
     * @param command what to start; its input must be {@link Stdin#none()} and its output {@link Capture#discard()} (both are the open pipes), and its error output is not
     *     captured in memory
     * @return a handle to the started process and its standard streams
     * @throws IOException when the process cannot be started
     * @throws NullPointerException when {@code command} is null
     * @throws IllegalArgumentException when the command asks for another input or output, or the system refuses an environment variable
     */
    public static Stdio start(Command command) throws IOException {
        Objects.requireNonNull(command, "command");
        if (!(command.stdin() instanceof Stdin.NoInput) || !(command.stdout() instanceof Capture.Discard) || command.stderr() instanceof Capture.InMemory) {
            throw new IllegalArgumentException("The input and output of a protocol process are its open pipes, and its error output is not captured.");
        }
        ProcessBuilder builder = builder(command).redirectOutput(ProcessBuilder.Redirect.PIPE);
        return new Stdio(builder.start(), command.grace(), command.endWait());
    }

    /** Live standard-I/O session with a child process started by {@link ToolProcess#start(Command)}. */
    public static final class Stdio implements AutoCloseable {
        private final Process process;
        private final Duration grace;
        private final Duration wait;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Stdio(Process process, Duration grace, Duration wait) {
            this.process = process;
            this.grace = grace;
            this.wait = wait;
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

        /**
         * Closes the input, gives the process the grace to end by itself, ends what is left of its tree and gives its streams back to the system: nothing is written after it,
         * and nothing new is read. An interrupt ends the grace and stays set. Calls after the first are no-ops.
         *
         * @return the processes of the tree that are still running; empty after the first call
         */
        public List<ProcessHandle> end() {
            if (!closed.compareAndSet(false, true)) {
                return List.of();
            }
            ProcessTree tree = ProcessTree.of(process);
            tree.look();
            // On threads of their own: a write that waits on a full pipe, or a program the process started that keeps the output open, would otherwise hold the close.
            Thread.ofVirtual().name("stdio-input-close").start(() -> release(process.getOutputStream()));
            try {
                process.waitFor(grace);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            List<ProcessHandle> survivors = tree.end(Duration.ZERO, wait);
            Thread.ofPlatform().daemon().name("stdio-output-close").start(() -> release(process.getInputStream()));
            return survivors;
        }

        /** As {@link #end()}. */
        @Override
        public void close() {
            end();
        }

        private static void release(Closeable stream) {
            try {
                stream.close();
            } catch (IOException ended) {
                // What was still to be written has no reader any more.
                log().log(System.Logger.Level.DEBUG, "A stream of an ended process did not close cleanly ({0})", ended.getClass().getSimpleName());
            }
        }
    }

    private static System.Logger log() {
        return System.getLogger(ToolProcess.class.getName());
    }
}
