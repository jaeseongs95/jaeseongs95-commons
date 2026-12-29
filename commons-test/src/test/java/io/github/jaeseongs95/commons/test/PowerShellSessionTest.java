// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIf;

/** The one PowerShell of a test run keeps its promises between scripts: an exit code, the output, variables for one script only, and a new session after a late script. */
@Timeout(300)
@EnabledIf(value = FileSystemFeatures.POWERSHELL_SHELL, disabledReason = "Windows PowerShell cannot be started on this machine")
class PowerShellSessionTest {
    private static final Duration BOUND = Duration.ofMinutes(2);

    private static PowerShellSession.Result run(String script, Map<String, String> environment) throws IOException {
        return PowerShellSession.shared().run(script, environment, BOUND);
    }

    @Test
    void aScriptGivesItsOutputAndAThrowGivesExitCodeOneWithTheErrorText() throws IOException {
        PowerShellSession.Result ran = run("Write-Output 'said-é'", Map.of());
        assertEquals(0, ran.exit(), ran.output());
        assertTrue(ran.output().contains("said-é"), ran.output());

        PowerShellSession.Result failed = run("throw 'fixture-broke'", Map.of());
        assertEquals(1, failed.exit(), failed.output());
        assertTrue(failed.output().contains("fixture-broke"), failed.output());
    }

    @Test
    void theVariablesAreSetForTheirScriptOnlyAndOnlyGlobalStateStays() throws IOException {
        PowerShellSession.Result ran = run("$inner = 'kept?'; $global:commonsFixtureKept = 'kept'; Write-Output \"v=$env:COMMONS_FIXTURE\"", Map.of("COMMONS_FIXTURE", "set value"));
        assertTrue(ran.output().contains("v=set value"), ran.output());

        PowerShellSession.Result next = run("Write-Output \"v=[$env:COMMONS_FIXTURE] inner=[$inner] global=[$global:commonsFixtureKept]\"", Map.of());

        assertTrue(next.output().contains("v=[] inner=[] global=[kept]"), next.output());
    }

    @Test
    void aScriptThatDoesNotEndInItsBoundEndsTheSessionAndTheNextCallStartsANewOne() throws IOException {
        PowerShellSession first = PowerShellSession.shared();
        assertSame(first, PowerShellSession.shared());

        PowerShellSession.Result late = first.run("Start-Sleep -Seconds 600", Map.of(), Duration.ZERO);

        assertEquals(1, late.exit());
        assertTrue(late.output().contains("did not finish"), late.output());
        PowerShellSession second = PowerShellSession.shared();
        assertNotSame(first, second);
        PowerShellSession.Result again = second.run("Write-Output 'new-session'", Map.of(), BOUND);
        assertEquals(0, again.exit(), again.output());
        assertFalse(again.output().isBlank());
    }
}
