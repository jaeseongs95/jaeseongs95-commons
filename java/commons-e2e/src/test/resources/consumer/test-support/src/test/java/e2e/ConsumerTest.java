// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.Awaiting;

class ConsumerTest {
    @Test
    void awaitsWhatAnotherThreadWrites(@TempDir Path folder) throws InterruptedException {
        Path answer = folder.resolve("answer");
        Thread writer = Thread.ofPlatform().start(() -> {
            try {
                Path draft = Files.writeString(folder.resolve("draft"), "42\n");
                Files.move(draft, answer, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        assertEquals("42", Awaiting.textOf(answer, Duration.ofSeconds(30)));
        writer.join();
    }
}
