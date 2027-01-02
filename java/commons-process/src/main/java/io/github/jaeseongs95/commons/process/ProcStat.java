// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Reads a process's procfs entry: its account, and its {@code stat} for telling a terminated zombie ({@code Z}) or dead ({@code X}/{@code x}) process on a host where
 * {@link ProcessHandle#isAlive()} still reports true for a child nobody collected. A host has a procfs when the root has {@code self/stat}; the file is decoded with
 * {@link StandardCharsets#ISO_8859_1} so that no byte of a command name fails the decoding.
 */
public final class ProcStat {

    private static final Path PROC_ROOT = Path.of("/proc");

    private ProcStat() {
    }

    /**
     * Whether the host's procfs reports {@code pid} as zombie or dead. Returns false when no procfs is mounted or the entry cannot be read.
     *
     * @param pid the process id
     * @param missingMeansDead whether a missing entry counts as dead
     * @return whether the process is a zombie or dead
     */
    public static boolean isZombieOrDead(long pid, boolean missingMeansDead) {
        return isZombieOrDead(PROC_ROOT, pid, missingMeansDead);
    }

    /**
     * Whether {@code procRoot} reports {@code pid} as zombie or dead. A root that is not absolute is no procfs: where the file system has drives, {@code /proc} is a folder of
     * the current one and says nothing about processes.
     *
     * @param procRoot the root of the procfs
     * @param pid the process id
     * @param missingMeansDead whether a missing {@code stat} file counts as dead
     * @return whether the process is a zombie or dead
     * @throws NullPointerException when {@code procRoot} is null
     */
    public static boolean isZombieOrDead(Path procRoot, long pid, boolean missingMeansDead) {
        if (pid <= 0 || !procRoot.isAbsolute() || !Files.isRegularFile(procRoot.resolve("self").resolve("stat"))) {
            return false;
        }
        try {
            return isZombieOrDeadStat(Files.readString(procRoot.resolve(Long.toString(pid)).resolve("stat"), StandardCharsets.ISO_8859_1));
        } catch (NoSuchFileException vanished) {
            return missingMeansDead;
        } catch (IOException unreadable) {
            return false;
        }
    }

    /** The owner of the entry of {@code pid}, which is the account of the process; empty when no procfs is mounted or it has none. */
    static Optional<String> ownerOf(long pid) {
        if (!PROC_ROOT.isAbsolute()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.getOwner(PROC_ROOT.resolve(Long.toString(pid)), LinkOption.NOFOLLOW_LINKS).getName());
        } catch (IOException untold) {
            return Optional.empty();
        }
    }

    /**
     * Whether the state character of a procfs {@code stat} line, the first after the last {@code ')'}, is zombie ({@code Z}) or dead ({@code X}/{@code x}). The last {@code ')'}
     * is located so that command names with spaces or parentheses are read safely.
     *
     * @param statContent the content of a {@code stat} file, or {@code null}
     * @return whether the line says zombie or dead
     */
    public static boolean isZombieOrDeadStat(@Nullable String statContent) {
        if (statContent == null) {
            return false;
        }
        int close = statContent.lastIndexOf(')');
        if (close < 0) {
            return false;
        }
        for (int i = close + 1; i < statContent.length(); i++) {
            char c = statContent.charAt(i);
            if (!Character.isWhitespace(c)) {
                return c == 'Z' || c == 'X' || c == 'x';
            }
        }
        return false;
    }
}
