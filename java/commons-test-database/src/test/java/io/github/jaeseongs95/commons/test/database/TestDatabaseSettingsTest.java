// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The connection of the tests of the managed schema has no default: a setting that is not given is an error that names it, so that a run without a database neither guesses one nor
 * skips a test. This class needs no database.
 */
@VeridgerKind("UNIT")
class TestDatabaseSettingsTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0006")
    void thePropertyComesBeforeTheVariableAndAMissingSettingIsNamed() {
        assertEquals("of the property", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> "of the property", _ -> "of the environment"));
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> null, _ -> null));
        assertTrue(failure.getMessage().contains("a.property") && failure.getMessage().contains("A_VARIABLE"), failure.getMessage());
    }

    @Test
    void aSettingIsThePropertyAndElseTheEnvironmentVariable() {
        assertEquals("of the property", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> "of the property", _ -> "of the environment"));
        assertEquals("of the environment", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> " ", _ -> "of the environment"));
    }

    @Test
    void aSettingThatIsNotGivenIsAnErrorThatNamesItAndTheTask() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> null, _ -> ""));
        for (String named : new String[] {"a.property", "A_VARIABLE", "databaseTest"}) {
            assertTrue(failure.getMessage().contains(named), failure.getMessage());
        }
        assertFalse(failure.getMessage().contains("businessDbTest"), failure.getMessage());
    }
}
