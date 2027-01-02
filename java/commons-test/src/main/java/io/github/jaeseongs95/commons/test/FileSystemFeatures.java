// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

/**
 * What the file system and the machine of a test do, asked of them and never read from the name of an operating system: a test that needs a behaviour names it, and runs wherever
 * that behaviour is. The text constants are the conditions of {@code @EnabledIf} and {@code @DisabledIf} (<a href="https://docs.junit.org/current/user-guide/#writing-tests-conditional-execution">JUnit, conditional test execution</a>).
 */
public final class FileSystemFeatures {
    private static final String HERE = "io.github.jaeseongs95.commons.test.FileSystemFeatures#";

    private FileSystemFeatures() {
    }

    /** A drive text ({@code C:\}) is an absolute path. */
    public static final String DRIVES = HERE + "drives";
    /** {@code //server/share} is the root of a network share. */
    public static final String SHARES = HERE + "shares";
    /** A backslash separates two names. */
    public static final String BACKSLASH_SEPARATES = HERE + "backslashSeparates";
    /** A name ending in a dot is read as the name without it (the Win32 name rules). */
    public static final String WIN32_NAMES = HERE + "win32Names";
    /** A lock of a file, and the sharing mode of an open one, stop other readers and renames. */
    public static final String MANDATORY_LOCKS = HERE + "mandatoryLocks";
    /** The file system keeps POSIX permission bits (and replaces or unlinks an open file). */
    public static final String POSIX = HERE + "posix";
    /** The file system can keep a file to its owner: it keeps POSIX permission bits or access lists. */
    public static final String OWNER_ONLY_STORAGE = HERE + "ownerOnlyStorage";
    /** Another letter case of a name is the same entry. */
    public static final String FOLDS_CASE = HERE + "foldsCase";
    /** The command interpreter {@code cmd.exe} can be started. */
    public static final String CMD_SHELL = HERE + "cmdShell";
    /** A POSIX shell ({@code sh}) can be started. */
    public static final String POSIX_SHELL = HERE + "posixShell";
    /** Windows PowerShell ({@code powershell}) can be started. */
    public static final String POWERSHELL_SHELL = HERE + "powerShell";
    /** The open descriptors of this process are listed in {@code /proc/self/fd}. */
    public static final String PROC_DESCRIPTORS = HERE + "procDescriptors";

    private static final long SHELL_SECONDS = 60;

    /**
     * Returns whether drive letters ({@code C:\}) are treated as absolute roots.
     *
     * @return {@code true} if drive-letter roots are recognized as absolute paths
     */
    public static boolean drives() {
        return Path.of("C:\\").isAbsolute();
    }

    /**
     * Returns whether UNC share roots ({@code //server/share}) are recognized as path roots.
     *
     * @return {@code true} if UNC share paths are recognized as roots
     */
    public static boolean shares() {
        return Path.of("//server/share/name").getNameCount() == 1;
    }

    /**
     * Returns whether backslashes act as path separators.
     *
     * @return {@code true} if {@code \} separates path segments
     */
    public static boolean backslashSeparates() {
        return Path.of("a\\b").getNameCount() == 2;
    }

    /**
     * Returns whether trailing dots in file names are ignored by the file system.
     *
     * @return {@code true} if trailing dots are stripped according to Win32 naming rules
     */
    public static boolean win32Names() {
        return inScratch(folder -> Files.exists(folder.resolve("probe.")));
    }

    /**
     * Returns whether the file system folds letter case in file names.
     *
     * @return {@code true} if names differing only in case refer to the same entry
     */
    public static boolean foldsCase() {
        return inScratch(folder -> Files.exists(folder.resolve("PROBE")));
    }

    /**
     * Returns whether file locks prevent other readers from reading a locked file.
     *
     * @return {@code true} if file locks are enforced against readers
     */
    public static boolean mandatoryLocks() {
        return inScratch(folder -> {
            Path file = folder.resolve("probe");
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE); var _ = channel.lock()) {
                return refusesReading(file);
            }
        });
    }

    /**
     * Returns whether the default file system supports POSIX file attribute views.
     *
     * @return {@code true} if the default file system supports {@code posix} views
     */
    public static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    /**
     * Returns whether the default file system can keep a file to its owner.
     *
     * @return {@code true} if it supports the {@code posix} or the {@code acl} view
     */
    public static boolean ownerOnlyStorage() {
        return posix() || FileSystems.getDefault().supportedFileAttributeViews().contains("acl");
    }

    /**
     * Returns whether {@code cmd.exe} can be started on this machine.
     *
     * @return {@code true} if {@code cmd.exe} can be executed
     */
    public static boolean cmdShell() {
        return HostShells.cmd().map(shell -> starts(shell.toString(), "/d", "/c", "exit 0")).orElse(false);
    }

    /**
     * Returns whether a POSIX {@code sh} shell can be started on this machine.
     *
     * @return {@code true} if {@code sh} can be executed
     */
    public static boolean posixShell() {
        return HostShells.posix().or(() -> HostShells.onPath("sh")).map(shell -> starts(shell.toString(), "-c", "exit 0")).orElse(false);
    }

    /**
     * Returns whether Windows PowerShell can be started on this machine.
     *
     * @return {@code true} if {@code powershell} can be executed
     */
    public static boolean powerShell() {
        return HostShells.powerShell().map(shell -> starts(shell.toString(), "-NoProfile", "-NonInteractive", "-Command", "exit 0")).orElse(false);
    }

    /** Whether the program can be started; one that starts and then fails or does not end is an error, not an absent shell. */
    private static boolean starts(String... command) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
        } catch (IOException notStartable) {
            return false;
        }
        try {
            if (!process.waitFor(SHELL_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException(command[0] + " did not end in " + SHELL_SECONDS + " seconds");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(command[0] + " ended with " + process.exitValue());
        }
        return true;
    }

    /**
     * Returns whether {@code /proc/self/fd} is available as a directory.
     *
     * @return {@code true} if {@code /proc/self/fd} exists as a directory
     */
    public static boolean procDescriptors() {
        return Files.isDirectory(Path.of("/proc/self/fd"));
    }

    /** The bytes of a locked file are read: refused is the answer asked for, not a failure. */
    private static boolean refusesReading(Path file) {
        try {
            Files.readAllBytes(file);
            return false;
        } catch (IOException refused) {
            return true;
        }
    }

    private interface Probe {
        boolean in(Path folder) throws IOException;
    }

    /** Asks in a folder of its own that holds one file named {@code probe}. */
    private static boolean inScratch(Probe probe) {
        try {
            Path folder = Files.createTempDirectory("feature-");
            Path file = Files.writeString(folder.resolve("probe"), "x");
            try {
                return probe.in(folder);
            } finally {
                Files.delete(file);
                Files.delete(folder);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
