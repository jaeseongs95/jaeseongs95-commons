// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

import io.github.jaeseongs95.commons.test.ChildJvm;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Security boundary tests for case-variant inherited environment variable handling in {@link ToolProcess}. */
@VeridgerKind("SEC")
class ToolProcessEnvironmentSecurityTest {
    private static String run(String variable, ToolProcess.Environment environment) throws IOException, InterruptedException {
        var command = ToolProcess.Command
                .of(ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments("env", variable).command(), Duration.ofMinutes(2), Duration.ZERO, Duration.ofSeconds(10))
                .withEnvironment(environment)
                .withOutput(ToolProcess.Capture.bytes(64 * 1024, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard());
        ToolProcess.Result result = ToolProcess.run(command);
        assertFalse(result.timedOut(), "the tool did not finish within its deadline");
        return new String(result.stdout().bytes(), StandardCharsets.UTF_8);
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
        var removed = ToolProcess.Environment.inherited().without(swapped);
        var overridden = ToolProcess.Environment.inherited().setting(Map.of(swapped, "replaced"));
        if (EnvironmentNames.hostIgnoresCase()) {
            assertEquals("<unset>", run(inherited, removed));
            assertEquals("replaced", run(inherited, overridden));
        } else {
            assertEquals(original, run(inherited, removed));
            assertEquals("replaced", run(swapped, overridden));
            assertEquals("<unset>", run(inherited, ToolProcess.Environment.inherited().without(inherited)));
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
