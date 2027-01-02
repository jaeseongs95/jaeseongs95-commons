// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The swap check passes a write that keeps its own content or refuses, and fails one that installs the file of another account. */
@VeridgerKind("SEC")
class SwappedFileTest {
    private static final String REFUSAL = "changed while it was written";

    @TempDir
    Path work;

    // TODO-CASE A write that sees the swapped file and refuses it passes the check.
    @Test
    void aRefusalWithTheAskedTextPasses() {
        SwappedFile.assertNeverInstalled(work, folder -> {
            move(folder);
            if (!"mine".equals(Files.readString(folder.resolve("target")))) {
                throw new IOException("outer", new IOException("the file " + REFUSAL));
            }
        }, () -> {
            throw new AssertionError("a refused write has put nothing into place");
        }, REFUSAL);
    }

    // TODO-CASE A write that fails for another reason does not pass as a refusal of the swap.
    @Test
    void anotherFailureIsNoRefusal() {
        AssertionError failure = assertThrows(AssertionError.class, () -> SwappedFile.assertNeverInstalled(work, _ -> {
            throw new IOException("the disk is full");
        }, () -> {
        }, REFUSAL));

        assertTrue(failure.getMessage().contains("the disk is full"), failure.getMessage());
    }

    // TODO-CASE A write that reports success and leaves the file of another account in place fails the check.
    @Test
    void aWriteThatInstallsTheOtherFileFails() {
        AssertionError failure = assertThrows(AssertionError.class,
                () -> SwappedFile.assertNeverInstalled(work, SwappedFileTest::move, () -> assertWritten(work), REFUSAL));

        assertTrue(failure.getMessage().contains("of another account"), failure.getMessage());
    }

    // TODO-CASE A write that cannot be swapped, because it moves nothing, is asked for its content.
    @Test
    void aWriteThatMovesNothingIsAskedForItsContent() {
        SwappedFile.assertNeverInstalled(work, folder -> Files.writeString(folder.resolve("target"), "mine"), () -> assertWritten(work), REFUSAL);
    }

    private static void move(Path folder) throws IOException {
        Files.move(Files.writeString(folder.resolve("draft"), "mine"), folder.resolve("target"));
    }

    private static void assertWritten(Path folder) {
        try {
            assertEquals("mine", Files.readString(folder.resolve("target")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
