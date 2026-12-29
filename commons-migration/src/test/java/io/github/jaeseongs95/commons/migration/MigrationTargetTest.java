// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
}
