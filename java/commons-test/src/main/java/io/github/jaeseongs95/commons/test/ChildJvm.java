// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.management.ManagementFactory;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one way a test starts another JVM on its own class path: where the {@code java} program is, the heap, the class path, the encoding of what the child prints and the wait
 * for its end are decided here, so that every test starts a child the same way on every operating system.
 *
 * <p>The program is the one that runs the test ({@code ProcessHandle.current().info().command()}, which Windows, Linux and macOS all report), not a name built from
 * {@code java.home} (which leans on Windows adding {@code .exe}); {@code java.home} is the fallback when the JVM does not report its command. The heap is the one the build
 * gives the tests' children (the system property {@code <prefix>.childHeap}) and the class path is the test's own ({@code <prefix>.classpath}, else {@code java.class.path}), where the
 * prefix is the one {@link #running(Class, String)} is given; {@link #running(Class)} reads no property of a build. A property that is not set adds no option, so a child never gets {@code -Xmxnull}. The child prints in UTF-8 whatever the machine's code page is.
 *
 * <p>The child gets none of the variables of {@link ChildEnvironment#JVM_OPTION_VARIABLES}, so that it runs with the options of the test only. A class path too long for a command line
 * goes into an argument file that the {@code java} launcher reads ({@code @file}); {@link Builder#argumentFileIn(Path)} asks for one whatever its length.
 */
public final class ChildJvm {
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final String HEAP_SUFFIX = ".childHeap";
    private static final String CLASSPATH_SUFFIX = ".classpath";
    private static final Set<String> JAVA_LAUNCHERS = Set.of("java", "java.exe", "javaw", "javaw.exe");
    /** A class path longer than this goes into an argument file: a command line of Windows holds 32,767 characters, options and arguments included. */
    private static final int LONGEST_INLINE_CLASSPATH = 8_000;
    /** The paths in the option of the coverage agent: its jar and the file that it appends to. */
    private static final Pattern AGENT_PATHS = Pattern.compile("(?<=^-javaagent:|[=,]destfile=)[^=,]+");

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
     * The option of the JaCoCo agent of this JVM, if it has one, with its paths made absolute so that it also works for a JVM started in another folder (Gradle names the files of the
     * agent from the folder of the module).
     *
     * @return the {@code -javaagent} option of the JaCoCo agent, or empty when this JVM runs without one
     */
    public static Optional<String> coverageAgent() {
        return ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(option -> option.startsWith("-javaagent:") && option.contains("jacocoagent")).findFirst()
                .map(ChildJvm::absoluteAgentPaths);
    }

    static String absoluteAgentPaths(String option) {
        return AGENT_PATHS.matcher(option).replaceAll(path -> Matcher.quoteReplacement(Path.of(path.group()).toAbsolutePath().toString()));
    }

    /** One argument of an argument file: in double quotes, with the escapes the launcher reads inside them. */
    static String quoted(String argument) {
        return "\"" + argument.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    /**
     * A child that runs an executable jar ({@code java -jar}); its class path is the jar's own.
     *
     * @param jar the jar to run
     * @return a builder for configuring and starting the child JVM
     */
    public static Builder runningJar(Path jar) {
        return new Builder(null, Objects.requireNonNull(jar, "jar"), null, null, "");
    }

    /**
     * A child that runs the {@code main} of the class on the test's own class path, with no heap limit of its own: no property of a build is read.
     *
     * @param mainClass the class whose {@code main} method will be launched
     * @return a builder for configuring and starting the child JVM
     */
    public static Builder running(Class<?> mainClass) {
        return new Builder(Objects.requireNonNull(mainClass, "mainClass").getName(), null, null, null, System.getProperty("java.class.path"));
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
        return new Builder(name, null, prefix + HEAP_SUFFIX, System.getProperty(prefix + HEAP_SUFFIX), System.getProperty(prefix + CLASSPATH_SUFFIX, System.getProperty("java.class.path")));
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
        private final @Nullable String mainClassName;
        private final @Nullable Path jar;
        /** Null when the child was made without the properties of a build. */
        private final @Nullable String heapProperty;
        private final List<String> arguments = new ArrayList<>();
        private final Map<String, String> environment = new LinkedHashMap<>();
        private final List<String> removed = new ArrayList<>(ChildEnvironment.JVM_OPTION_VARIABLES);
        private final List<String> jvmOptions = new ArrayList<>();
        private @Nullable Path argumentFolder;
        private @Nullable String agent;
        private @Nullable String heap;
        private String classpath;
        private @Nullable Path workingDirectory;
        private Duration timeout = DEFAULT_TIMEOUT;

        private Builder(@Nullable String mainClassName, @Nullable Path jar, @Nullable String heapProperty, @Nullable String heap, String classpath) {
            this.mainClassName = mainClassName;
            this.jar = jar;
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
         * Options that go to the JVM before the class path (system properties, {@code -XX} options).
         *
         * @param values JVM options to append
         * @return this builder
         */
        public Builder jvmOptions(String... values) {
            jvmOptions.addAll(List.of(values));
            return this;
        }

        /**
         * Removes more variables from the environment the child inherits, case aside, besides {@link ChildEnvironment#JVM_OPTION_VARIABLES}. A variable set with
         * {@link #environment(String, String)} is still there.
         *
         * @param names variable names to remove
         * @return this builder
         */
        public Builder removeEnvironment(String... names) {
            removed.addAll(List.of(names));
            return this;
        }

        /**
         * Writes the options and the class path into an argument file in {@code folder}, which the test deletes with the folder.
         *
         * @param folder an existing folder of the test
         * @return this builder
         */
        public Builder argumentFileIn(Path folder) {
            this.argumentFolder = Objects.requireNonNull(folder, "folder");
            return this;
        }

        /**
         * Gives the child the JaCoCo agent of this JVM when it has one, so that what the child runs counts for the coverage (the agent appends to the same file).
         *
         * @return this builder
         */
        public Builder withCoverageAgent() {
            this.agent = coverageAgent().orElse(null);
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
         * The whole command line, program first. With {@link #argumentFileIn(Path)} the options and the class path are written there and named by {@code @file}; without it they are
         * on the line, however long it is. {@link #start()} and {@link #run()} make an argument file of their own for a class path that is too long.
         *
         * @return immutable list of command-line arguments starting with the {@code java} executable
         */
        public List<String> command() {
            Path folder = argumentFolder;
            if (folder == null) {
                List<String> command = new ArrayList<>();
                command.add(javaProgram().toString());
                command.addAll(options());
                command.addAll(target());
                return List.copyOf(command);
            }
            return commandWith(argumentFile(folder));
        }

        private List<String> commandWith(Path file) {
            List<String> command = new ArrayList<>();
            command.add(javaProgram().toString());
            command.add("@" + file.toAbsolutePath());
            command.addAll(arguments);
            return List.copyOf(command);
        }

        private List<String> options() {
            List<String> options = new ArrayList<>();
            if (agent != null) {
                options.add(agent);
            }
            if (heap != null) {
                options.add("-Xmx" + heap);
                if (heapProperty != null) {
                    options.add("-D" + heapProperty + "=" + heap);
                }
            }
            options.add("-Dstdout.encoding=UTF-8");
            options.add("-Dstderr.encoding=UTF-8");
            options.addAll(jvmOptions);
            return options;
        }

        /** What is run and with which arguments. */
        private List<String> target() {
            List<String> target = new ArrayList<>(launch());
            target.addAll(arguments);
            return target;
        }

        private List<String> launch() {
            Path runnable = jar;
            if (runnable != null) {
                return List.of("-jar", runnable.toString());
            }
            return List.of("-cp", classpath, Objects.requireNonNull(mainClassName));
        }

        /** The launcher reads an argument file in the native encoding; a character it cannot hold fails the write. */
        private Path argumentFile(Path folder) {
            List<String> lines = new ArrayList<>();
            options().forEach(option -> lines.add(quoted(option)));
            launch().forEach(part -> lines.add(quoted(part)));
            try {
                Path file = Files.createTempFile(folder, "jvm", ".args");
                Files.write(file, lines, Charset.forName(System.getProperty("native.encoding")));
                return file;
            } catch (IOException failure) {
                throw new UncheckedIOException("the argument file of the child JVM cannot be written", failure);
            }
        }

        /** The argument file a start makes for itself, or null when the command line will do. */
        private @Nullable Path ownArgumentFile() throws IOException {
            if (argumentFolder != null || classpath.length() <= LONGEST_INLINE_CLASSPATH) {
                return null;
            }
            return argumentFile(Files.createTempDirectory("child-jvm-args-"));
        }

        private static void discard(@Nullable Path file) {
            if (file == null) {
                return;
            }
            try {
                Files.deleteIfExists(file);
                Files.deleteIfExists(Objects.requireNonNull(file.getParent()));
            } catch (IOException failure) {
                throw new UncheckedIOException("the argument file of the child JVM cannot be deleted: " + file, failure);
            }
        }

        private ProcessBuilder processBuilder(@Nullable Path ownFile) {
            ProcessBuilder builder = new ProcessBuilder(ownFile == null ? command() : commandWith(ownFile)).redirectErrorStream(true);
            if (workingDirectory != null) {
                builder.directory(workingDirectory.toFile());
            }
            ChildEnvironment.remove(builder.environment(), removed);
            ChildEnvironment.putAll(builder.environment(), environment);
            return builder;
        }

        /**
         * Starts the child with its standard error merged into its standard output, for a test that reads or ends it itself.
         *
         * @return the started child process
         * @throws IOException if starting the process fails
         */
        public Process start() throws IOException {
            Path file = ownArgumentFile();
            Process process;
            try {
                process = processBuilder(file).start();
            } catch (IOException | RuntimeException failure) {
                discard(file);
                throw failure;
            }
            // The launcher reads the file when it starts, which this JVM is not told of; the end of the child is the moment it surely has.
            if (file != null) {
                process.onExit().thenRun(() -> discard(file));
            }
            return process;
        }

        /**
         * Starts the child, waits for its end for at most the timeout and returns its exit code and its output (standard output and error together). A child that does not end in time,
         * or whose wait is interrupted, is killed with its descendants; the wait then fails, for a timeout with what the child had printed.
         *
         * @return the child's exit code and merged output
         * @throws IOException if starting the process or reading its captured output fails
         * @throws InterruptedException if the current thread is interrupted while waiting for the child
         */
        public Result run() throws IOException, InterruptedException {
            Path output = Files.createTempFile("child-jvm-", ".out");
            try {
                Path file = ownArgumentFile();
                try {
                    return ended(processBuilder(file).redirectOutput(output.toFile()).start(), output, timeout);
                } finally {
                    discard(file);
                }
            } finally {
                Files.deleteIfExists(output);
            }
        }

        /** What the process left once it ended; one that does not end in time is killed with its descendants, and the wait fails with what it had printed to the file. */
        static Result ended(Process process, Path output, Duration timeout) throws IOException, InterruptedException {
            try {
                if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    kill(process);
                    process.waitFor(10, TimeUnit.SECONDS);
                    throw new AssertionError("the child JVM did not end in " + timeout + "; it printed: " + printed(output));
                }
                return new Result(process.exitValue(), printed(output));
            } finally {
                // An interrupted wait must not leave the child behind with its ports and connections.
                if (process.isAlive()) {
                    kill(process);
                }
            }
        }

        private static void kill(Process process) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }

        /** The output as text; a character cut short by the end of a killed child is replaced, not an error. */
        private static String printed(Path output) throws IOException {
            return StandardCharsets.UTF_8.decode(ByteBuffer.wrap(Files.readAllBytes(output))).toString();
        }
    }
}
