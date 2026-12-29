// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The connection of the tests of the business schema has no default: a setting that is not given is an error that names it, so that a run without a database neither guesses one nor
 * skips a test. This class needs no database.
 */
class TestDatabaseSettingsTest {
    @Test
    void aSettingIsThePropertyAndElseTheEnvironmentVariable() {
        assertEquals("of the property", TestDatabase.setting("a.property", "A_VARIABLE", _ -> "of the property", _ -> "of the environment"));
        assertEquals("of the environment", TestDatabase.setting("a.property", "A_VARIABLE", _ -> " ", _ -> "of the environment"));
    }

    @Test
    void aSettingThatIsNotGivenIsAnErrorThatNamesItAndTheTask() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> TestDatabase.setting("a.property", "A_VARIABLE", _ -> null, _ -> ""));
        for (String named : new String[] {"a.property", "A_VARIABLE", "businessDbTest"}) {
            assertTrue(failure.getMessage().contains(named), failure.getMessage());
        }
    }
}
