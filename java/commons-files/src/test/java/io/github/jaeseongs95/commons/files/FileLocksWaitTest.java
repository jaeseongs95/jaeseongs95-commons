// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FaultFileSystem;

/** {@link FileLocks#lock}: the wait with a limit, the turn of the threads of one process, and what is given back when it fails. */
@VeridgerKind("UNIT")
class FileLocksWaitTest {
    /** Only a hang reaches it. */
    private static final long STUCK_SECONDS = 60;

    @TempDir
    Path dir;

    private static Executable lockAndClose(Path file, Duration limit) {
        return () -> FileLocks.lock(file, limit).close();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0233")
    void aSecondThreadWaitsForTheFirst() throws Exception {
        Path file = Files.createFile(dir.resolve("a.lck"));
        CountDownLatch waiting = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            FileLocks.Held held = FileLocks.lock(file, Duration.ofSeconds(5));
            Future<Boolean> second = pool.submit(() -> {
                waiting.countDown();
                try (FileLocks.Held mine = FileLocks.lock(file, Duration.ofSeconds(STUCK_SECONDS))) {
                    return mine.lock().isValid();
                }
            });
            assertTrue(waiting.await(STUCK_SECONDS, TimeUnit.SECONDS));
            assertFalse(second.isDone(), "the second thread is still waiting while the first holds the lock");
            held.close();
            assertTrue(second.get(STUCK_SECONDS, TimeUnit.SECONDS));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0234")
    void aWaitPastItsLimitIsBusy() throws Exception {
        Path file = Files.createFile(dir.resolve("b.lck"));
        FileLocks.Held held = FileLocks.lock(file, Duration.ofSeconds(5));
        long started = System.nanoTime();
        assertTrue(assertThrows(FileLocks.Busy.class, lockAndClose(file, Duration.ofMillis(200))).getMessage().contains("200 ms"));
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofMillis(150)) >= 0);
        held.close();
        held.close();
        assertFalse(held.lock().isValid(), "the lock went with its channel");
        try (FileLocks.Held mine = FileLocks.lock(file, Duration.ofMillis(200))) {
            assertTrue(mine.lock().isValid(), "the turn was given back");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0235")
    void aMissingLockFileIsNotMade() throws Exception {
        Path file = dir.resolve("missing.lck");
        assertThrows(NoSuchFileException.class, lockAndClose(file, Duration.ofSeconds(5)));
        assertTrue(Files.notExists(file));
        Files.createFile(file);
        try (FileLocks.Held mine = FileLocks.lock(file, Duration.ofMillis(200))) {
            assertTrue(mine.lock().isValid());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0236")
    void aTurnIsNotKeptAfterItsLastUser() throws Exception {
        Path file = Files.createFile(dir.resolve("turn.lck"));
        try (FileLocks.Held held = FileLocks.lock(file, Duration.ofSeconds(5))) {
            assertTrue(held.lock().isValid() && FileLocks.hasTurn(file));
            assertThrows(FileLocks.Busy.class, lockAndClose(file, Duration.ZERO));
            assertTrue(FileLocks.hasTurn(file), "the holder still has it after the waiter gave up");
        }
        assertFalse(FileLocks.hasTurn(file), "the last user took the turn out of the table");
        try (FileLocks.Held again = FileLocks.lock(file, Duration.ofSeconds(5))) {
            assertTrue(again.lock().isValid());
        }
        assertFalse(FileLocks.hasTurn(file));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0237")
    void aLimitBeyondTheClockIsTheLongestWait() throws Exception {
        Path file = Files.createFile(dir.resolve("long.lck"));
        for (Duration longest : new Duration[] {Duration.ofMillis(Long.MAX_VALUE), Duration.ofSeconds(Long.MAX_VALUE)}) {
            try (FileLocks.Held held = FileLocks.lock(file, longest)) {
                assertTrue(held.lock().isValid());
                assertThrows(FileLocks.Busy.class, lockAndClose(file, Duration.ofMillis(-1)));
            }
        }
        assertFalse(FileLocks.hasTurn(file));
        assertTrue(new FileLocks.Busy(file, Duration.ofSeconds(Long.MAX_VALUE)).getMessage().contains(Long.MAX_VALUE + " ms"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0238")
    void aRefusedLockClosesItsChannel() throws Exception {
        FaultFileSystem files = new FaultFileSystem(FileSystems.getDefault());
        Path real = Files.createFile(dir.resolve("refused.lck"));
        Path file = files.wrap(real);
        try (FileChannel other = FileChannel.open(real, StandardOpenOption.WRITE); FileLock outside = other.lock()) {
            assertTrue(outside.isValid());
            assertThrows(OverlappingFileLockException.class, lockAndClose(file, Duration.ofSeconds(5)));
        }
        assertEquals(1, files.asynchronousChannels().size());
        assertTrue(files.asynchronousChannels().stream().noneMatch(AsynchronousFileChannel::isOpen));
        assertFalse(FileLocks.hasTurn(file));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0239")
    void anErrorGivesTheTurnBack() throws Exception {
        Path real = Files.createFile(dir.resolve("error.lck"));
        LinkageError broken = new LinkageError("broken");
        FaultFileSystem opening = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.WRITE, _ -> {
            throw broken;
        });
        assertSame(broken, assertThrows(LinkageError.class, lockAndClose(opening.wrap(real), Duration.ofSeconds(5))));
        assertFalse(FileLocks.hasTurn(opening.wrap(real)));

        FaultFileSystem waiting = new FaultFileSystem(FileSystems.getDefault()).failingLocks(broken);
        assertSame(broken, assertThrows(LinkageError.class, lockAndClose(waiting.wrap(real), Duration.ofSeconds(5))));
        assertEquals(List.of("simulated CLOSE failure"), java.util.Arrays.stream(broken.getSuppressed()).map(Throwable::getMessage).toList());
        assertEquals(1, waiting.asynchronousChannels().size());
        assertTrue(waiting.asynchronousChannels().stream().noneMatch(AsynchronousFileChannel::isOpen));
        assertFalse(FileLocks.hasTurn(waiting.wrap(real)));
    }
}
