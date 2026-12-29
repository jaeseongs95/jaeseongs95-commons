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

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * What the file system and the machine of a test do, asked of them and never read from the name of an operating system: a test that needs a behaviour names it, and runs wherever
 * that behaviour is. The text constants are the conditions of {@code @EnabledIf} and {@code @DisabledIf} (<a href="https://docs.junit.org/current/user-guide/#writing-tests-conditional-execution">JUnit, conditional test execution</a>).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FileSystemFeatures {
    private static final String HERE = "io.github.jaeseongs95.commons.test.FileSystemFeatures#";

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

    public static boolean drives() {
        return Path.of("C:\\").isAbsolute();
    }

    public static boolean shares() {
        return Path.of("//server/share/name").getNameCount() == 1;
    }

    public static boolean backslashSeparates() {
        return Path.of("a\\b").getNameCount() == 2;
    }

    public static boolean win32Names() {
        return inScratch(folder -> Files.exists(folder.resolve("probe.")));
    }

    public static boolean foldsCase() {
        return inScratch(folder -> Files.exists(folder.resolve("PROBE")));
    }

    public static boolean mandatoryLocks() {
        return inScratch(folder -> {
            Path file = folder.resolve("probe");
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE); var _ = channel.lock()) {
                return refusesReading(file);
            }
        });
    }

    public static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    public static boolean cmdShell() {
        return starts("cmd.exe", "/d", "/c", "exit 0");
    }

    public static boolean posixShell() {
        return starts("sh", "-c", "exit 0");
    }

    public static boolean powerShell() {
        return starts("powershell", "-NoProfile", "-NonInteractive", "-Command", "exit 0");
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
