// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Security boundary tests for case-variant inherited environment variable handling in {@link ToolProcess}. */
@VeridgerKind("SEC")
class ToolProcessEnvironmentSecurityTest {
    private static final Duration LONG = Duration.ofMinutes(2);
    private static final Duration KILL_GRACE = Duration.ofSeconds(10);

    @TempDir
    Path temporary;

    private Path scratchHome;

    @BeforeEach
    void prepareScratchHome() throws IOException {
        scratchHome = ScratchHomes.ownerOnly(temporary);
    }

    private ToolProcess.Outcome run(ToolProcess.Request request) throws IOException, InterruptedException {
        return ToolProcess.run(request, scratchHome, ScratchHomes.PREFIX, KILL_GRACE);
    }

    private static List<String> probe(String... arguments) {
        return ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments(arguments).command();
    }

    private static ToolProcess.Request request(String... arguments) {
        return ToolProcess.Request.of(probe(arguments), ToolProcess.Stderr.DISCARD, LONG);
    }

    private static ToolProcess.Finished finished(ToolProcess.Outcome outcome) {
        return switch (outcome) {
            case ToolProcess.Finished done -> done;
            case ToolProcess.TimedOut _ -> throw new AssertionFailedError("the tool did not finish within its deadline");
            case ToolProcess.Overflowed _ -> throw new AssertionFailedError("the tool wrote more than its limit");
        };
    }

    private static String text(ToolProcess.Finished done) {
        byte[] output = done.output();
        assertNotNull(output);
        return new String(output, StandardCharsets.UTF_8);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0016")
    void caseVariantInheritedEnvironmentIsHandledAccordingToHostCaseSensitivity() throws Exception {
        Set<String> needed = ChildJvm.LOADER_VARIABLES;
        String inherited = System.getenv().keySet().stream()
                .filter(key -> key.matches("[A-Za-z_][A-Za-z0-9_]*") && key.chars().anyMatch(Character::isLetter)
                        && !needed.contains(key.toLowerCase(Locale.ROOT)))
                .findFirst().orElseThrow(() -> new AssertionFailedError("this process has no lettered variable"));
        String original = System.getenv(inherited);
        String swapped = swapAsciiCase(inherited);
        Map<String, String> removed = new HashMap<>();
        removed.put(swapped, null);
        Map<String, String> overridden = new HashMap<>();
        overridden.put(swapped, "replaced");
        if (EnvironmentNames.hostIgnoresCase()) {
            assertEquals("<unset>", text(finished(run(request("env", inherited).withEnvironment(removed)))));
            assertEquals("replaced", text(finished(run(request("env", inherited).withEnvironment(overridden)))));
        } else {
            assertEquals(original, text(finished(run(request("env", inherited).withEnvironment(removed)))));
            assertEquals("replaced", text(finished(run(request("env", swapped).withEnvironment(overridden)))));
            Map<String, String> exactRemoved = new HashMap<>();
            exactRemoved.put(inherited, null);
            assertEquals("<unset>", text(finished(run(request("env", inherited).withEnvironment(exactRemoved)))));
        }
    }

    private static String swapAsciiCase(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            out.append(Character.isUpperCase(ch) ? Character.toLowerCase(ch) : Character.toUpperCase(ch));
        }
        return out.toString();
    }
}
