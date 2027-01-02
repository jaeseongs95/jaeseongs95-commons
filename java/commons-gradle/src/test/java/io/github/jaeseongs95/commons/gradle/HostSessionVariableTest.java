// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which variables of the shell that starts Gradle a test run takes out of its environment ({@link TestIsolation}). */
@VeridgerKind("SEC")
class HostSessionVariableTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0288")
    @ValueSource(strings = {"PRODUCT", "PRODUCT_STATE_DIR", "CLAUDE_CODE_SESSION_ID", "CODEX_HOME", "GEMINI_CLI", "ANTIGRAVITY_AGENT", "antigravity_conversation_id", "ANTHROPIC_API_KEY", "OPENAI_API_KEY"})
    void aVariableOfAHostSessionIsTakenOut(String name) {
        assertTrue(TestIsolation.hostSessionVariables("PRODUCT").matcher(name).matches(), name);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0289")
    @ValueSource(strings = {"PATH", "JAVA_HOME", "MY_CLAUDE_CODE", "PRODUCTIVITY", "CLAUDEBOX"})
    void anyOtherVariableStays(String name) {
        assertFalse(TestIsolation.hostSessionVariables("PRODUCT").matcher(name).matches(), name);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0290")
    void aBlankEnvironmentPrefixDoesNotStripArbitraryVariables() {
        var blank = TestIsolation.hostSessionVariables("   ");
        assertFalse(blank.matcher("PATH").matches());
        assertFalse(blank.matcher("JAVA_HOME").matches());
        assertTrue(blank.matcher("CLAUDE_CODE_SESSION_ID").matches());
    }
}
