// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Where the shells of this host are. Each answer is an executable file that was looked at, never a guess from the name of an operating system. Whether a shell also runs is asked by
 * {@link FileSystemFeatures}.
 */
public final class HostShells {
    private static final Path POSIX_SH = Path.of("/bin/sh");
    private static final Path BASH = Path.of("/bin/bash");
    private static final long GIT_SECONDS = 60;

    private HostShells() {
    }

    /**
     * The command interpreter {@code cmd.exe}: the one {@code ComSpec} names, that of the system folder, else the one on {@code PATH}. Only an absolute path is answered, so that
     * what is started never depends on the folder the test runs in.
     *
     * @return the executable, or empty
     */
    public static Optional<Path> cmd() {
        return executableFile(System.getenv("ComSpec")).filter(Path::isAbsolute)
                .or(() -> underSystemRoot("System32", "cmd.exe").filter(Path::isAbsolute))
                .or(() -> onPath("cmd.exe").filter(Path::isAbsolute));
    }

    /**
     * Windows PowerShell ({@code powershell.exe}): that of the system folder, else the one on {@code PATH}.
     *
     * @return the executable, or empty
     */
    public static Optional<Path> powerShell() {
        return underSystemRoot("System32", "WindowsPowerShell", "v1.0", "powershell.exe").or(() -> onPath("powershell"));
    }

    /**
     * The shell of the system, {@code /bin/sh}, and no other. A test that runs with any {@code sh} it can find adds {@code .or(() -> onPath("sh"))} or {@link #gitSh()}.
     *
     * @return the executable, or empty
     */
    public static Optional<Path> posix() {
        return executableFile(POSIX_SH);
    }

    /**
     * The {@code sh} of the Git installation whose {@code git} is on {@code PATH}, looked for in the folders above what {@code git --exec-path} names (Git for Windows keeps it in
     * {@code usr/bin}, which is not on {@code PATH}). Every call starts a {@code git} process.
     *
     * @return the executable, or empty when there is no {@code git} or no {@code sh} beside it
     * @throws IllegalStateException when {@code git} cannot be run, fails or does not end
     */
    public static Optional<Path> gitSh() {
        return onPath("git").flatMap(git -> shellAbove(execPath(git)));
    }

    /** The first {@code usr/bin/sh} or {@code bin/sh} in {@code folder} or a folder above it. */
    static Optional<Path> shellAbove(Path folder) {
        for (Path above = folder; above != null; above = above.getParent()) {
            for (String candidate : List.of("usr/bin/sh", "bin/sh", "usr/bin/sh.exe", "bin/sh.exe")) {
                Optional<Path> found = executableFile(above.resolve(candidate));
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private static Path execPath(Path git) {
        try {
            Path output = Files.createTempFile("git-exec-path-", ".out");
            try {
                // A file and not a pipe takes the output, so that the time limit holds while the program writes nothing.
                Process process = new ProcessBuilder(git.toString(), "--exec-path").redirectErrorStream(true).redirectOutput(output.toFile()).start();
                try {
                    if (!process.waitFor(GIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("git --exec-path did not end in " + GIT_SECONDS + " seconds");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while git --exec-path ran", interrupted);
                } finally {
                    process.destroyForcibly();
                }
                String text = new String(Files.readAllBytes(output), StandardCharsets.UTF_8).strip();
                if (process.exitValue() != 0 || text.isEmpty()) {
                    throw new IllegalStateException("git --exec-path ended with " + process.exitValue() + ": " + text);
                }
                return Path.of(text);
            } finally {
                Files.delete(output);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("git --exec-path could not run", e);
        }
    }

    /**
     * A Bash: {@code /bin/bash}, else the {@code sh} on {@code PATH}, which is a Bash where Git brings it (a {@code bash} on {@code PATH} may be the launcher of another system).
     *
     * @return the executable, or empty
     */
    public static Optional<Path> bash() {
        return executableFile(BASH).or(() -> onPath("sh"));
    }

    /**
     * The first executable named {@code name} (and {@code name.exe}) in the folders of {@code PATH}; an empty entry is the current folder.
     *
     * @param name the program name
     * @return the executable, or empty
     */
    public static Optional<Path> onPath(String name) {
        return onPath(name, System.getenv("PATH"));
    }

    static Optional<Path> onPath(String name, @Nullable String path) {
        if (path == null || path.isBlank()) {
            return Optional.empty();
        }
        List<String> suffixes = name.endsWith(".exe") ? List.of("") : List.of("", ".exe");
        for (String raw : path.split(Pattern.quote(File.pathSeparator))) {
            String entry = raw.strip().replace("\"", "");
            for (String suffix : suffixes) {
                Optional<Path> found = executableFile((entry.isEmpty() ? "." : entry) + File.separator + name + suffix);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> underSystemRoot(String first, String... more) {
        String root = System.getenv("SystemRoot");
        if (root == null || root.isBlank()) {
            return Optional.empty();
        }
        Path file = Path.of(root, first);
        for (String name : more) {
            file = file.resolve(name);
        }
        return executableFile(file.toString());
    }

    /** A text that names no path on this host is no executable. */
    private static Optional<Path> executableFile(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return executableFile(Path.of(text));
        } catch (InvalidPathException notAPath) {
            return Optional.empty();
        }
    }

    private static Optional<Path> executableFile(Path file) {
        return Files.isRegularFile(file) && Files.isExecutable(file) ? Optional.of(file) : Optional.empty();
    }
}
