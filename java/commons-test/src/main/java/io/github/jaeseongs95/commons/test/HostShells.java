// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Where the shells of this host are. Each answer is an executable file that was looked at, never a guess from the name of an operating system. Whether a shell also runs is asked by
 * {@link FileSystemFeatures}.
 */
public final class HostShells {
    private static final Path POSIX_SH = Path.of("/bin/sh");
    private static final Path BASH = Path.of("/bin/bash");

    private HostShells() {
    }

    /**
     * The command interpreter {@code cmd.exe}: the one {@code ComSpec} names, that of the system folder, else the one on {@code PATH}.
     *
     * @return the executable, or empty
     */
    public static Optional<Path> cmd() {
        return executableFile(System.getenv("ComSpec")).or(() -> underSystemRoot("System32", "cmd.exe")).or(() -> onPath("cmd.exe"));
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
     * A POSIX shell: {@code /bin/sh}, else the {@code sh} on {@code PATH} (the one Git brings on Windows).
     *
     * @return the executable, or empty
     */
    public static Optional<Path> posix() {
        return executableFile(POSIX_SH).or(() -> onPath("sh"));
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
