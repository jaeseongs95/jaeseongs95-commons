// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A program started away from the process that starts it: no input, its output and error appended to a log file, and it goes on when the starter ends.
 *
 * <p>On a POSIX host it gets a session of its own, so that closing the terminal of the starter does not hang it up. On Windows it inherits only the handles of the log and of
 * {@code NUL}, not the pipes that an enclosing caller holds, which would keep that caller waiting as long as the program runs. Where neither can be done it is a plain process.
 */
public final class DetachedProcess {

    /**
     * The shell script that starts the program without the session and the process group of the client. A program that stays in the session of its starter ends with it when a
     * terminal is closed (the terminal hangs up its session: SIGHUP). The script is the argument of {@code sh -c}; the command follows as {@code "$@"}. In this order:
     * {@code setsid} (util-linux: the program becomes the leader of a session of its own; the process of the shell is no process group leader, so setsid does not fork and the
     * process that the client watches is the program), the {@code setsid} of Perl's POSIX module (the same call, where there is no command of that name), and last the program
     * that ignores SIGHUP (an ignored signal stays ignored through {@code exec}, and the JVM leaves a signal that it finds ignored as it is).
     */
    static final String DETACH_SCRIPT = "if command -v setsid >/dev/null 2>&1; then exec setsid \"$@\"; "
            + "elif command -v perl >/dev/null 2>&1; then exec perl -MPOSIX -e 'defined POSIX::setsid() or die; exec @ARGV or die' \"$@\"; "
            + "else trap '' HUP; exec \"$@\"; fi";
    private static final Path POSIX_SH = Path.of("/bin/sh");

    private DetachedProcess() {
    }

    /** What is known of a started program while it starts. */
    public interface Started extends AutoCloseable {

        /**
         * Whether it runs.
         *
         * @return whether it is alive
         */
        boolean isAlive();

        /**
         * The exit code of a program that has ended.
         *
         * @return the code
         */
        int exitValue();

        /** Releases what the starter holds of the program; the program goes on. */
        @Override
        void close();
    }

    /** What starts a program: {@link DetachedProcess#system()}, unless a test gives a program of its own. */
    public interface Starter {

        /**
         * Starts a program as {@link DetachedProcess#start} does.
         *
         * @param command the program and its arguments
         * @param environment the whole environment of the program
         * @param directory its working directory
         * @param logFile where its output goes, appended
         * @return the started program
         * @throws IOException when it cannot be started
         */
        Started start(List<String> command, Map<String, String> environment, Path directory, Path logFile) throws IOException;
    }

    /**
     * The starter of this host.
     *
     * @return the starter
     */
    public static Starter system() {
        return new SystemStarter();
    }

    /** {@link DetachedProcess#start} as a {@link Starter}: a class, so that a call to a program that runs makes no call site for it. */
    private static final class SystemStarter implements Starter {

        @Override
        public Started start(List<String> command, Map<String, String> environment, Path directory, Path logFile) throws IOException {
            return DetachedProcess.start(command, environment, directory, logFile);
        }
    }

    /**
     * Whether a program started here gets a session of its own, and so has no desktop: a caller tells such a Java program to be headless.
     *
     * @return whether the host has the POSIX shell that does it
     */
    public static boolean startsSessionOfItsOwn() {
        return hasPosixShell(POSIX_SH);
    }

    /**
     * Starts a program.
     *
     * @param command the program and its arguments
     * @param environment the whole environment of the program
     * @param directory its working directory
     * @param logFile where its output and error go, appended
     * @return the started program
     * @throws IOException when it cannot be started
     */
    public static Started start(List<String> command, Map<String, String> environment, Path directory, Path logFile) throws IOException {
        if (hasPosixShell(POSIX_SH)) {
            return direct(detached(command), environment, directory, logFile);
        }
        if (WindowsIsolatedProcess.isSupported()) {
            return WindowsIsolatedProcess.spawn(command, environment, directory, logFile);
        }
        return direct(command, environment, directory, logFile);
    }

    /**
     * Whether {@code shell} is the POSIX shell of this host: an absolute path of this file system that names an executable file. Where the file system has drives,
     * {@code /bin/sh} names no file of its own: it would be read against the drive of the current folder, where any user may have put a file of that name.
     */
    static boolean hasPosixShell(Path shell) {
        return shell.isAbsolute() && Files.isExecutable(shell);
    }

    /** The command that starts the program in a session of its own: {@code sh -c <script> sh <command>}. */
    static List<String> detached(List<String> command) {
        List<String> shell = new ArrayList<>(List.of("/bin/sh", "-c", DETACH_SCRIPT, "sh"));
        shell.addAll(command);
        return shell;
    }

    private static Started direct(List<String> command, Map<String, String> environment, Path directory, Path logFile) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        builder.environment().clear();
        builder.environment().putAll(environment);
        Process process = builder.start();
        // no input: the program reads nothing from the client, and an open pipe would tie it to this process
        process.getOutputStream().close();
        return new Started() {
            @Override
            public boolean isAlive() {
                return process.isAlive();
            }

            @Override
            public int exitValue() {
                return process.exitValue();
            }

            @Override
            public void close() {
                // a Process holds no handle that has to be released here
            }
        };
    }
}
