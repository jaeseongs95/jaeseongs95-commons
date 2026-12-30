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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** The environment values of a command may be secrets: neither the text of a request nor the refusal of a variable shows one. */
@VeridgerKind("SEC")
class ToolProcessRequestTextTest {
    private static final String SECRET = "s3cr3t-value";

    @TempDir
    Path temporary;

    @Test
    @VeridgerCase("CF-TC-SEC-0003")
    void noEnvironmentValueIsShownByARequestOrByTheRefusalOfAVariable() {
        Map<String, @Nullable String> environment = new LinkedHashMap<>();
        environment.put("TOKEN", SECRET);
        environment.put("GONE", null);
        String text = ToolProcess.Request.of(List.of("tool"), ToolProcess.Stderr.DISCARD, Duration.ofSeconds(1)).withEnvironment(environment).toString();
        assertTrue(text.contains("environment={TOKEN=<hidden>, GONE=<unset>}"), text);
        assertFalse(text.contains(SECRET), text);

        // a NUL is refused by every system, and the JDK's own message quotes the refused value
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> {
            try (ToolProcess.Stdio _ = ToolProcess.startStdio(List.of("tool"), temporary, Map.of("TOKEN", SECRET + '\0'), Duration.ofSeconds(10))) {
                fail("startStdio should have rejected NUL in environment value");
            }
        });
        assertTrue(refused.getMessage().contains("TOKEN"), refused.getMessage());
        assertFalse(refused.getMessage().contains(SECRET), refused.getMessage());
        assertNull(refused.getCause());
    }
}
