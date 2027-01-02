// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ChildJvm;

/** The step that gives a new file its name where the file system has no hard links ({@link AtomicFiles#moveInTurn}). */
@VeridgerKind("INT")
class AtomicFilesTurnsTest {
    @TempDir
    Path folder;

    private Path draftWith(Path target, String content) throws IOException {
        return Files.writeString(AtomicFiles.createDraft(target), content, StandardCharsets.UTF_8);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0064")
    void aNameThatIsFreeIsGivenAndATakenOneIsLeft() throws IOException {
        Path target = folder.resolve("host-id");
        assertTrue(AtomicFiles.moveInTurn(draftWith(target, "first"), target));
        assertFalse(AtomicFiles.moveInTurn(draftWith(target, "second"), target));
        assertEquals("first", Files.readString(target, StandardCharsets.UTF_8));
    }

    // TODO-CASE A name that leaves no room for its lock file is still given once, and a name that leaves room keeps the lock file it had.
    @Test
    void theLongestNamesTakeTurnsToo() throws IOException {
        Path longest = folder.resolve("x".repeat(255));
        assertTrue(AtomicFiles.moveInTurn(draftWith(longest, "first"), longest));
        assertFalse(AtomicFiles.moveInTurn(draftWith(longest, "second"), longest));
        assertEquals("first", Files.readString(longest, StandardCharsets.UTF_8));

        String fits = "y".repeat(249);
        assertTrue(AtomicFiles.moveInTurn(draftWith(folder.resolve(fits), "first"), folder.resolve(fits)));
        assertTrue(Files.exists(folder.resolve("." + fits + ".lock")));
    }

    /** Another program that has the turn: it says so, and names its file and ends its turn when its standard input ends. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class OtherWriter {
        static void main(String[] args) throws IOException {
            Path target = Path.of(args[0]);
            Path lock = target.resolveSibling("." + target.getFileName() + ".lock");
            try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock turn = channel.lock()) {
                System.out.println("turn " + turn.isValid());
                System.out.flush();
                System.in.readAllBytes();
                Files.writeString(target, "theirs", StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0065")
    void aWriterWaitsForTheTurnOfAnotherProgramAndFindsTheNameTaken() throws Exception {
        Path target = folder.resolve("host-id");
        Path draft = draftWith(target, "mine");
        Process other = ChildJvm.running(OtherWriter.class).arguments(target.toString()).start();
        try (BufferedReader said = other.inputReader(StandardCharsets.UTF_8)) {
            assertEquals("turn true", said.readLine());
            FutureTask<Boolean> mine = new FutureTask<>(() -> AtomicFiles.moveInTurn(draft, target));
            Thread.ofPlatform().daemon().start(mine);
            assertThrows(TimeoutException.class, () -> mine.get(1, TimeUnit.SECONDS), "the name is not given while another program has the turn");
            other.getOutputStream().close();
            assertFalse(mine.get(60, TimeUnit.SECONDS));
            assertEquals("theirs", Files.readString(target, StandardCharsets.UTF_8));
        } finally {
            other.destroyForcibly();
        }
    }
}
