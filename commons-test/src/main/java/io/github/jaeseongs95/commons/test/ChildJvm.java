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
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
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
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ChildJvm {
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final String HEAP_SUFFIX = ".childHeap";
    private static final String CLASSPATH_SUFFIX = ".classpath";

    /**
     * The names (in lower case) of the variables a child keeps when a test starts it with an emptied environment: what the operating system's loader and the JVM need to start
     * a program at all (the program search path, the system folder and the temporary folders of Windows, and their POSIX counterparts that share the names). A test that empties
     * a child's environment keeps these and nothing else, so that what it removes is only what it asks about.
     */
    public static final java.util.Set<String> LOADER_VARIABLES = java.util.Set.of("path", "pathext", "systemroot", "systemdrive", "windir", "temp", "tmp", "tmpdir", "comspec");

    /** The {@code java} program that runs this JVM. */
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
     */
    public static boolean isJava(ProcessHandle process) {
        return process.info().command().map(ChildJvm::isJavaProgramName).orElse(false);
    }

    /** Whether the file name of this command is a {@code java} launcher's, case aside. */
    public static boolean isJavaProgramName(String command) {
        Path name = command.isEmpty() ? null : Path.of(command).getFileName();
        return name != null && name.toString().toLowerCase(java.util.Locale.ROOT).startsWith("java");
    }

    /** A child that runs the {@code main} of the class on the test's own class path, with no heap limit of its own: no property of a build is read. */
    public static Builder running(Class<?> mainClass) {
        return new Builder(Objects.requireNonNull(mainClass, "mainClass").getName(), null, null, System.getProperty("java.class.path"));
    }

    /**
     * A child that runs the {@code main} of the class, with what the build gives the children of its tests.
     *
     * @param propertyPrefix the start of the system properties of the build that runs the test, without the last dot: {@code <prefix>.childHeap} is the heap of the child and
     *     {@code <prefix>.classpath} its class path
     */
    public static Builder running(Class<?> mainClass, String propertyPrefix) {
        String name = Objects.requireNonNull(mainClass, "mainClass").getName();
        String prefix = Objects.requireNonNull(propertyPrefix, "propertyPrefix");
        return new Builder(name, prefix + HEAP_SUFFIX, System.getProperty(prefix + HEAP_SUFFIX), System.getProperty(prefix + CLASSPATH_SUFFIX, System.getProperty("java.class.path")));
    }

    /** What a finished child left. */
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

        /** The arguments of the {@code main}. */
        public Builder arguments(String... values) {
            arguments.addAll(List.of(values));
            return this;
        }

        /** The {@code -Xmx} value ({@code 64m}); {@code null} gives the child no limit of its own. */
        public Builder heap(@Nullable String value) {
            this.heap = value;
            return this;
        }

        /** Replaces the class path of the child (the default is the test's own). */
        public Builder classpath(String value) {
            this.classpath = Objects.requireNonNull(value, "classpath");
            return this;
        }

        public Builder workingDirectory(Path directory) {
            this.workingDirectory = directory;
            return this;
        }

        /** Adds a variable to the environment the child inherits. */
        public Builder environment(String name, String value) {
            environment.put(name, value);
            return this;
        }

        public Builder timeout(Duration value) {
            this.timeout = Objects.requireNonNull(value, "timeout");
            return this;
        }

        /** The whole command line, program first. */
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

        /** Starts the child with its standard error merged into its standard output, for a test that reads or ends it itself. */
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
