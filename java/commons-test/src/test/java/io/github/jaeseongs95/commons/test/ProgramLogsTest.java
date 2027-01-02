// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** A secret or a stack trace in a log fails the check, and the failure does not repeat the secret. */
@VeridgerKind("SEC")
class ProgramLogsTest {
    private static final String SECRET = "s3cret-value";

    @TempDir
    Path work;

    // TODO-CASE Logs with no secret and no trace pass, and a file that is no log is not read.
    @Test
    void cleanLogsPass() throws IOException {
        Files.writeString(work.resolve("server.log"), "started at port 1 (ready)\n");
        Files.writeString(Files.createDirectory(work.resolve("run")).resolve("command.out"), "done\n");
        Files.writeString(work.resolve("settings.properties"), SECRET);

        ProgramLogs.assertNoneOf(work, List.of(SECRET));
    }

    // TODO-CASE A secret in a log fails the check with the name of the file and without the secret.
    @Test
    void aSecretIsFoundAndNotRepeated() throws IOException {
        Files.writeString(Files.createDirectory(work.resolve("run")).resolve("command.out"), "token=" + SECRET + "\n");

        AssertionError failure = assertThrows(AssertionError.class, () -> ProgramLogs.assertNoneOf(work, List.of("other", SECRET)));

        assertTrue(failure.getMessage().contains("command.out"), failure.getMessage());
        assertFalse(failure.getMessage().contains(SECRET), failure.getMessage());
    }

    // TODO-CASE A stack trace in a log, also one of a class of a named module, fails the check.
    @Test
    void aStackTraceIsFound() throws IOException {
        for (String trace : List.of("\tat org.example.Server.<init>(Server.java:3)", "\tat java.base/java.lang.Thread.run(Thread.java:1)",
                "Caused by: java.io.IOException", "Exception in thread \"main\" java.lang.Error")) {
            Path folder = Files.createTempDirectory(work, "trace-");
            Files.writeString(folder.resolve("server.log"), "line\r\n" + trace + "\r\nline\r\n");

            AssertionError failure = assertThrows(AssertionError.class, () -> ProgramLogs.assertNoneOf(folder, List.of(SECRET)), trace);

            assertTrue(failure.getMessage().contains("server.log"), failure.getMessage());
        }
    }

    // TODO-CASE A check that has no log or no secret to look for does not pass.
    @Test
    void nothingToLookAtIsNoPass() throws IOException {
        assertThrows(AssertionError.class, () -> ProgramLogs.assertNoneOf(work, List.of(SECRET)));
        Files.writeString(work.resolve("server.log"), "ok\n");
        assertThrows(IllegalArgumentException.class, () -> ProgramLogs.assertNoneOf(work, List.of()));
        assertThrows(IllegalArgumentException.class, () -> ProgramLogs.assertNoneOf(work, List.of("")));
    }
}
