// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The environment values of a command may be secrets: neither the text of a request nor the refusal of a variable shows one. */
@VeridgerKind("SEC")
class ToolProcessRequestTextTest {
    private static final String SECRET = "s3cr3t-value";

    @TempDir
    Path temporary;

    @Test
    @VeridgerCase("CF-TC-SEC-0003")
    void noEnvironmentValueIsShownByARequestOrByTheRefusalOfAVariable() {
        var command = ToolProcess.Command.of(List.of("tool"), Duration.ofSeconds(1), Duration.ZERO, Duration.ofSeconds(1))
                .withEnvironment(ToolProcess.Environment.inherited().without("GONE").setting(Map.of("TOKEN", SECRET)));
        String text = command.toString();
        assertTrue(text.contains("set={TOKEN=<hidden>}"), text);
        assertFalse(text.contains(SECRET), text);

        // a NUL is refused by every system, and the JDK's own message quotes the refused value
        var refusedCommand = command.inDirectory(temporary).withEnvironment(ToolProcess.Environment.inherited().setting(Map.of("TOKEN", SECRET + '\0')));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> {
            try (ToolProcess.Stdio _ = ToolProcess.start(refusedCommand)) {
                fail("start should have rejected NUL in environment value");
            }
        });
        assertTrue(refused.getMessage().contains("TOKEN"), refused.getMessage());
        assertFalse(refused.getMessage().contains(SECRET), refused.getMessage());
        assertNull(refused.getCause());
    }
}
