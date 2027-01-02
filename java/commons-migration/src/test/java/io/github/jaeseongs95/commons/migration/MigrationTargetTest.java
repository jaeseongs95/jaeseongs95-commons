// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MigrationTargetTest {
    /** Databases in use have these tables: another name would find an empty history and apply every script again. */
    @ParameterizedTest
    @CsvSource({
        "app, history, db/settings, app.history, history_progress",
        "app, expand_history, db/expand, app.expand_history, expand_history_progress",
        "other, contract_history, db/contract, other.contract_history, contract_history_progress"
    })
    void aHistoryKeepsItsSchemaItsTablesAndTheFolderOfItsScripts(@Untainted String schema, @Untainted String table, String location, String qualified, String progress) {
        MigrationTarget target = new MigrationTarget(schema, table, location);
        assertEquals(schema, target.schema());
        assertEquals(table, target.table());
        assertEquals(qualified, target.qualified());
        assertEquals(progress, target.progressName());
        assertEquals(location, target.location());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "1abc", "a.b", "a-b", "a;DROP TABLE x"})
    void rejectsInvalidSchemaOrTableIdentifiers(@Untainted String bad) {
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget(bad, "history", "db/main"));
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", bad, "db/main"));
    }

    // TODO-CASE a table name whose key names would pass the identifier length of a database is refused
    @Test
    void aTableNameTooLongForTheNamesOfItsKeysIsRefused() {
        String longest = "t".repeat(51);
        assertEquals(63, ("pk_" + new MigrationTarget("app", longest, "db/main").progressName()).length());
        assertEquals(longest + "_lock", new MigrationTarget("app", longest, "db/main").lockName());
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", longest + "t", "db/main"));
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void rejectsNullArgumentsAndBlankLocation() {
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget(nullValue(), "history", "db/main"));
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", nullValue(), "db/main"));
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", "history", nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", "history", ""));
        assertThrows(IllegalArgumentException.class, () -> new MigrationTarget("app", "history", "   "));
    }
}
