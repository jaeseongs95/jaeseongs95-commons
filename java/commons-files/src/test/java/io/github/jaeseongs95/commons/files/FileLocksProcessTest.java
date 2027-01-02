// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** {@link FileLocks} against the lock of another process and against a second name of the same file. */
@VeridgerKind("CLI")
class FileLocksProcessTest {

    @TempDir
    Path dir;

    // TODO-CASE against another process the wait blocks until it lets go and is Busy while it keeps the lock
    @Test
    void anotherProcessIsWaitedFor() throws Exception {
        Path file = Files.createFile(dir.resolve("c.lck"));
        Process process = ChildJvm.running(Holder.class).arguments(file.toString()).heap("32m").start();
        try (BufferedReader out = process.inputReader(StandardCharsets.UTF_8);
                Writer in = process.outputWriter(StandardCharsets.UTF_8)) {
            assertEquals("HELD", out.readLine());

            assertThrows(FileLocks.Busy.class, () -> FileLocks.lock(file, Duration.ofMillis(300)).close());
            assertTrue(process.isAlive(), "the wait ended at its limit while the other process still held the lock");

            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<Boolean> waiter = pool.submit(() -> {
                    try (FileLocks.Held mine = FileLocks.lock(file, Duration.ofSeconds(60))) {
                        return mine.lock().isValid();
                    }
                });
                assertFalse(waiter.isDone());
                in.write("\n");
                in.flush();
                assertTrue(waiter.get(30, TimeUnit.SECONDS), "the lock came when the other process let go");
            }
        } finally {
            process.destroyForcibly().waitFor();
        }
    }

    // TODO-CASE two names of one lock file share one turn
    @Test
    void twoNamesOfOneFileShareATurn() throws Exception {
        Path real = Files.createDirectory(dir.resolve("real"));
        Path file = Files.createFile(real.resolve("dup.lck"));
        Path alias = dir.resolve("alias");
        LinkFixtures.directoryLink(alias, real);
        Path aliasFile = alias.resolve("dup.lck");

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> waiter;
            try (FileLocks.Held held = FileLocks.lock(file, Duration.ofSeconds(5))) {
                assertTrue(held.lock().isValid());
                assertThrows(FileLocks.Busy.class, () -> FileLocks.lock(aliasFile, Duration.ofMillis(200)).close());
                waiter = pool.submit(() -> {
                    try (FileLocks.Held mine = FileLocks.lock(aliasFile, Duration.ofSeconds(60))) {
                        return mine.lock().isValid();
                    }
                });
                assertFalse(waiter.isDone());
            }
            assertTrue(waiter.get(30, TimeUnit.SECONDS), "the lock came through the other name when the first let go");
        }
        assertFalse(FileLocks.hasTurn(file));
    }

    /** The other process: holds the lock of the file named by its argument, says so on its output, and lets go at any input. */
    public static final class Holder {
        private Holder() {
        }

        static void main(String[] args) throws IOException {
            try (FileChannel channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.CREATE, StandardOpenOption.READ,
                    StandardOpenOption.WRITE); FileLock lock = channel.lock()) {
                System.out.println(lock.isValid() ? "HELD" : "NOT HELD");
                System.out.flush();
                System.out.println("LETTING GO AT " + System.in.read());
            }
        }
    }
}
