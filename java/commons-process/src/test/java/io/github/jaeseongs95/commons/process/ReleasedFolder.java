// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

/**
 * Waits until the operating system has let go of a folder after the processes that used it were killed. A killed process holds its working folder and its files until the
 * operating system has finished ending it. Measured on Windows 11 with JDK 25.0.5: what looks at the process anew by its id ({@link ProcessHandle#isAlive()}, and the wait of a
 * {@link ProcessHandle#onExit()} that begins after {@code destroyForcibly}) says it has ended within a millisecond of the kill, tens of milliseconds before it has gone; a handle
 * opened while it ran (the {@link Process} object's own, or the wait of an {@link ProcessHandle#onExit()} that had begun before the kill) waits for the real end, after which the
 * folder can be renamed at once. The JDK begins the wait of an {@link ProcessHandle#onExit()} on a thread of its own a little after it is asked for. A test
 * that waits the wrong way would have JUnit's cleanup of its temporary folder fail, so it checks here first. The wait ends when the folder can be renamed (and is renamed back);
 * a folder that stays held for the whole wait is a failure, not something to skip.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ReleasedFolder {
    private static final RetryTemplate WAIT = new RetryTemplate(RetryPolicy.builder().includes(IOException.class).delay(Duration.ofMillis(50)).maxRetries(120).build());

    /** Returns when {@code folder} can be renamed; throws {@link AssertionError} when it still cannot after about six seconds. */
    public static void await(Path folder) {
        Path aside = folder.resolveSibling(folder.getFileName() + ".released");
        try {
            WAIT.execute(() -> {
                Files.move(folder, aside);
                Files.move(aside, folder);
                return folder;
            });
        } catch (RetryException stillHeld) {
            throw new AssertionError("The folder is still held by a process that was killed: " + folder, stillHeld);
        }
    }
}
