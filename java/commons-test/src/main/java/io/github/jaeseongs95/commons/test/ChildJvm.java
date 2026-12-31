// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

/**
 * The one way a test starts another JVM on its own class path: where the {@code java} program is, the heap, the class path, the encoding of what the child prints and the wait
 * for its end are decided here, so that every test starts a child the same way on every operating system.
 *
 * <p>The program is the one that runs the test ({@code ProcessHandle.current().info().command()}, which Windows, Linux and macOS all report), not a name built from
 * {@code java.home} (which leans on Windows adding {@code .exe}); {@code java.home} is the fallback when the JVM does not report its command. The heap is the one the build
 * gives the tests' children (the system property {@code <prefix>.childHeap}) and the class path is the test's own ({@code <prefix>.classpath}, else {@code java.class.path}), where the
 * prefix is the one {@link #running(Class, String)} is given; {@link #running(Class)} reads no property of a build. A property that is not set adds no option, so a child never gets {@code -Xmxnull}. The child prints in UTF-8 whatever the machine's code page is.
 */
public final class ChildJvm {
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final String HEAP_SUFFIX = ".childHeap";
    private static final String CLASSPATH_SUFFIX = ".classpath";
    private static final Set<String> JAVA_LAUNCHERS = Set.of("java", "java.exe", "javaw", "javaw.exe");

    private ChildJvm() {
    }

    /**
     * The names (in lower case) of the variables a child keeps when a test starts it with an emptied environment: what the operating system's loader and the JVM need to start
     * a program at all (the program search path, the system folder and the temporary folders of Windows, and their POSIX counterparts that share the names). A test that empties
     * a child's environment keeps these and nothing else, so that what it removes is only what it asks about.
     */
    public static final Set<String> LOADER_VARIABLES = Set.of("path", "pathext", "systemroot", "systemdrive", "windir", "temp", "tmp", "tmpdir", "comspec");

    /**
     * The {@code java} program that runs this JVM.
     *
     * @return path to the {@code java} executable
     */
    public static Path javaProgram() {
        var reported = ProcessHandle.current().info().command();
        if (reported.isPresent()) {
            return Path.of(reported.get());
        }
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        for (String name : List.of("java", "java.exe")) {
            if (Files.isRegularFile(bin.resolve(name))) {
                return bin.resolve(name);
            }
        }
        throw new IllegalStateException("no java program found: this JVM does not report its command and java.home has none in " + bin);
    }

    /**
     * Whether a program is a {@code java} launcher ({@code java}, {@code java.exe}, {@code javaw.exe}): told by the file name of its command, case aside, so no operating
     * system is asked. A process whose command the system does not report is none.
     *
     * @param process the process handle to inspect
     * @return {@code true} if the process command is a {@code java} launcher
     */
    public static boolean isJava(ProcessHandle process) {
        return process.info().command().map(ChildJvm::isJavaProgramName).orElse(false);
    }

    /**
     * Whether the file name of this command is a {@code java} launcher's ({@code java}, {@code java.exe}, {@code javaw}, or {@code javaw.exe}), case aside.
     *
     * @param command executable path or file name
     * @return {@code true} if the file name matches a {@code java} launcher
     */
    public static boolean isJavaProgramName(String command) {
        Path name = command.isEmpty() ? null : Path.of(command).getFileName();
        return name != null && JAVA_LAUNCHERS.contains(name.toString().toLowerCase(Locale.ROOT));
    }

    /**
     * A child that runs the {@code main} of the class on the test's own class path, with no heap limit of its own: no property of a build is read.
     *
     * @param mainClass the class whose {@code main} method will be launched
     * @return a builder for configuring and starting the child JVM
     */
    public static Builder running(Class<?> mainClass) {
        return new Builder(Objects.requireNonNull(mainClass, "mainClass").getName(), null, null, System.getProperty("java.class.path"));
    }

    /**
     * A child that runs the {@code main} of the class, with what the build gives the children of its tests.
     *
     * @param mainClass the class whose {@code main} method will be launched
     * @param propertyPrefix the start of the system properties of the build that runs the test, without the last dot: {@code <prefix>.childHeap} is the heap of the child and
     *     {@code <prefix>.classpath} its class path
     * @return a builder for configuring and starting the child JVM
     */
    public static Builder running(Class<?> mainClass, String propertyPrefix) {
        String name = Objects.requireNonNull(mainClass, "mainClass").getName();
        String prefix = Objects.requireNonNull(propertyPrefix, "propertyPrefix");
        return new Builder(name, prefix + HEAP_SUFFIX, System.getProperty(prefix + HEAP_SUFFIX), System.getProperty(prefix + CLASSPATH_SUFFIX, System.getProperty("java.class.path")));
    }

    /**
     * What a finished child left.
     *
     * @param exitCode process exit code
     * @param output merged UTF-8 standard output and standard error
     */
    public record Result(int exitCode, String output) {
    }

    /** The command and the way to wait for one child. */
    public static final class Builder {
        private final String mainClassName;
        /** Null when the child was made without the properties of a build. */
        private final @Nullable String heapProperty;
        private final List<String> arguments = new ArrayList<>();
        private final Map<String, String> environment = new LinkedHashMap<>();
        private @Nullable String heap;
        private String classpath;
        private @Nullable Path workingDirectory;
        private Duration timeout = DEFAULT_TIMEOUT;

        private Builder(String mainClassName, @Nullable String heapProperty, @Nullable String heap, String classpath) {
            this.mainClassName = mainClassName;
            this.heapProperty = heapProperty;
            this.heap = heap;
            this.classpath = classpath;
        }

        /**
         * The arguments of the {@code main}.
         *
         * @param values program arguments to append
         * @return this builder
         */
        public Builder arguments(String... values) {
            arguments.addAll(List.of(values));
            return this;
        }

        /**
         * The {@code -Xmx} value ({@code 64m}); {@code null} gives the child no limit of its own.
         *
         * @param value maximum heap size string, or {@code null} for no explicit limit
         * @return this builder
         */
        public Builder heap(@Nullable String value) {
            this.heap = value;
            return this;
        }

        /**
         * Replaces the class path of the child (the default is the test's own).
         *
         * @param value the class path string passed to {@code -cp}
         * @return this builder
         */
        public Builder classpath(String value) {
            this.classpath = Objects.requireNonNull(value, "classpath");
            return this;
        }

        /**
         * Sets the working directory of the child process.
         *
         * @param directory the working directory for the child process
         * @return this builder
         */
        public Builder workingDirectory(Path directory) {
            this.workingDirectory = directory;
            return this;
        }

        /**
         * Adds a variable to the environment the child inherits.
         *
         * @param name environment variable name
         * @param value environment variable value
         * @return this builder
         */
        public Builder environment(String name, String value) {
            environment.put(name, value);
            return this;
        }

        /**
         * Sets the maximum time {@link #run()} waits before killing the child process.
         *
         * @param value maximum wait duration
         * @return this builder
         */
        public Builder timeout(Duration value) {
            this.timeout = Objects.requireNonNull(value, "timeout");
            return this;
        }

        /**
         * The whole command line, program first.
         *
         * @return immutable list of command-line arguments starting with the {@code java} executable
         */
        public List<String> command() {
            List<String> command = new ArrayList<>();
            command.add(javaProgram().toString());
            if (heap != null) {
                command.add("-Xmx" + heap);
                if (heapProperty != null) {
                    command.add("-D" + heapProperty + "=" + heap);
                }
            }
            command.add("-Dstdout.encoding=UTF-8");
            command.add("-Dstderr.encoding=UTF-8");
            command.add("-cp");
            command.add(classpath);
            command.add(mainClassName);
            command.addAll(arguments);
            return List.copyOf(command);
        }

        /**
         * Starts the child with its standard error merged into its standard output, for a test that reads or ends it itself.
         *
         * @return the started child process
         * @throws IOException if starting the process fails
         */
        public Process start() throws IOException {
            ProcessBuilder builder = new ProcessBuilder(command()).redirectErrorStream(true);
            if (workingDirectory != null) {
                builder.directory(workingDirectory.toFile());
            }
            builder.environment().putAll(environment);
            return builder.start();
        }

        /**
         * Starts the child, waits for its end for at most the timeout and returns its exit code and its output (standard output and error together). A child that does not end in time
         * is killed with its descendants and the wait fails, with what it had printed.
         *
         * @return the child's exit code and merged output
         * @throws IOException if starting the process or reading its captured output fails
         * @throws InterruptedException if the current thread is interrupted while waiting for the child
         */
        public Result run() throws IOException, InterruptedException {
            Path output = Files.createTempFile("child-jvm-", ".out");
            try {
                ProcessBuilder builder = new ProcessBuilder(command()).redirectErrorStream(true).redirectOutput(output.toFile());
                if (workingDirectory != null) {
                    builder.directory(workingDirectory.toFile());
                }
                builder.environment().putAll(environment);
                return ended(builder.start(), output, timeout);
            } finally {
                Files.deleteIfExists(output);
            }
        }

        /** What the process left once it ended; one that does not end in time is killed with its descendants, and the wait fails with what it had printed to the file. */
        static Result ended(Process process, Path output, Duration timeout) throws IOException, InterruptedException {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
                throw new AssertionError("the child JVM did not end in " + timeout + "; it printed: " + printed(output));
            }
            return new Result(process.exitValue(), printed(output));
        }

        /** The output as text; a character cut short by the end of a killed child is replaced, not an error. */
        private static String printed(Path output) throws IOException {
            return StandardCharsets.UTF_8.decode(ByteBuffer.wrap(Files.readAllBytes(output))).toString();
        }
    }
}
