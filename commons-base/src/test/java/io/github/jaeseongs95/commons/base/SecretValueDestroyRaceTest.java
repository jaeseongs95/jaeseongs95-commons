// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Reading a secret while another thread destroys it: a read gives the whole value or is refused. */
@VeridgerKind("UNIT")
class SecretValueDestroyRaceTest {
    /** Large, so that copying and overwriting take long enough to overlap. */
    private static final int SIZE = 4 * 1024 * 1024;
    private static final int ROUNDS = 10;
    private static final int READERS = 4;
    private static final long LIMIT_SECONDS = 60;

    @Test
    @VeridgerCase("CF-TC-UNIT-0010")
    void aReadThatMeetsADestroyGivesTheWholeValueOrThrows() throws Exception {
        char[] characters = new char[SIZE];
        byte[] encoded = new byte[SIZE];
        Random random = new Random(1);
        for (int i = 0; i < SIZE; i++) {
            characters[i] = (char) ('!' + random.nextInt('~' - '!'));
            encoded[i] = (byte) characters[i];
        }
        String text = new String(characters);
        try (ExecutorService threads = Executors.newFixedThreadPool(READERS)) {
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    SecretValue secret = SecretValue.of(text);
                    CountDownLatch start = new CountDownLatch(1);
                    CountDownLatch reading = new CountDownLatch(READERS);
                    List<Future<Integer>> readers = new ArrayList<>();
                    for (int reader = 0; reader < READERS; reader++) {
                        BooleanSupplier whole = reader % 2 == 0
                                ? () -> Arrays.equals(encoded, secret.revealBytes())
                                : () -> Arrays.equals(characters, secret.reveal());
                        readers.add(threads.submit(readUntilRefused(whole, start, reading)));
                    }
                    start.countDown();
                    assertTrue(reading.await(LIMIT_SECONDS, TimeUnit.SECONDS), "every reader has read the live value");
                    secret.destroy();
                    for (Future<Integer> reader : readers) {
                        // a reader ends only by the refusal of a read; the limit fails a reader that never gets one
                        assertEquals(0, reader.get(LIMIT_SECONDS, TimeUnit.SECONDS), "reads that gave a partly overwritten value");
                    }
                }
            } finally {
                threads.shutdownNow();
            }
            assertTrue(threads.awaitTermination(LIMIT_SECONDS, TimeUnit.SECONDS), "the readers end");
        }
    }

    /** Reads until a read is refused; the result is the number of reads that did not give the whole value. */
    private static Callable<Integer> readUntilRefused(BooleanSupplier whole, CountDownLatch start, CountDownLatch reading) {
        return () -> {
            start.await();
            int torn = 0;
            boolean first = true;
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    if (!whole.getAsBoolean()) {
                        torn++;
                    }
                } catch (IllegalStateException refused) {
                    return torn;
                }
                if (first) {
                    first = false;
                    reading.countDown();
                }
            }
            throw new InterruptedException("stopped before a read was refused");
        };
    }
}
