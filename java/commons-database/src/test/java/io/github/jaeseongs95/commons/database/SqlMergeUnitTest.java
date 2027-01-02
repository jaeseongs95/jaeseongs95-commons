// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Unit boundary tests for {@link SqlMerge}: null/blank validation, missing keys/values, and nullable {@code set}/{@code insertOnly} values. */
@VeridgerKind("UNIT")
class SqlMergeUnitTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0803")
    void rejectsNullOrBlankIdentifiersAndNullKeyValue() {
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "  "));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key(nullValue(), "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key(" ", "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", null));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").set(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").set("", "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").insertOnly(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, "app.t").insertOnly(" ", "v"));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0804")
    void requiresKeysAndUpdateValueColumns() {
        SqlMerge noKeys = SqlMerge.into(DatabaseProduct.H2, "app.t").set("v", 1);
        assertThrows(IllegalStateException.class, noKeys::existsSql);
        assertThrows(IllegalStateException.class, noKeys::insertSql);
        assertThrows(IllegalStateException.class, noKeys::insertParams);
        assertThrows(IllegalStateException.class, noKeys::updateSql);
        assertThrows(IllegalStateException.class, noKeys::updateParams);

        SqlMerge keyOnly = SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", 1);
        assertEquals("SELECT COUNT(*) FROM app.t WHERE id = ?", keyOnly.existsSql());
        assertEquals("INSERT INTO app.t (id) VALUES (?)", keyOnly.insertSql());
        assertArrayEquals(new Object[] {1}, keyOnly.insertParams());
        assertThrows(IllegalStateException.class, keyOnly::updateSql);
        assertThrows(IllegalStateException.class, keyOnly::updateParams);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0273")
    void rejectsNamesThatAreNotIdentifiersAndColumnsNamedTwice() {
        for (String table : new String[] {"a.b.c", "t; DROP TABLE x", "t --", "\"T\"", "1t"}) {
            assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(DatabaseProduct.H2, table), table);
        }
        SqlMerge merge = SqlMerge.into(DatabaseProduct.H2, "t").key("id", 1);
        assertThrows(IllegalArgumentException.class, () -> merge.set("a.b", 1));
        assertThrows(IllegalArgumentException.class, () -> merge.set("ID", 1));
        assertThrows(IllegalArgumentException.class, () -> merge.increment("id", 1));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0274")
    void onlyPostgresHasOneStatementForTheWrite() {
        List<String> columns = List.of("id", "note", "writes");
        assertEquals(Optional.of("INSERT INTO app.t AS merged (id, note, writes) VALUES (?, ?, ?) ON CONFLICT (id) DO UPDATE SET note = EXCLUDED.note, writes = merged.writes + 1"),
                DatabaseProduct.POSTGRESQL.dialect().insertOnConflict("app.t", columns, List.of("id"), List.of("note"), List.of("writes")));
        assertEquals(Optional.of("INSERT INTO app.t AS merged (id, note, writes) VALUES (?, ?, ?) ON CONFLICT (id) DO NOTHING"),
                DatabaseProduct.POSTGRESQL.dialect().insertOnConflict("app.t", columns, List.of("id"), List.of(), List.of()));
        for (DatabaseProduct product : DatabaseProduct.values()) {
            if (product != DatabaseProduct.POSTGRESQL) {
                assertEquals(Optional.empty(), product.dialect().insertOnConflict("t", columns, List.of("id"), List.of(), List.of()), product.name());
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0805")
    void acceptsNullableValuesInSetAndInsertOnly() {
        SqlMerge merge = SqlMerge.into(DatabaseProduct.H2, "app.t").key("id", "k1").set("note", null).insertOnly("extra", null);
        assertEquals("UPDATE app.t SET note = ? WHERE id = ?", merge.updateSql());
        assertArrayEquals(new Object[] {null, "k1"}, merge.updateParams());
        assertEquals("INSERT INTO app.t (id, note, extra) VALUES (?, ?, ?)", merge.insertSql());
        assertArrayEquals(new Object[] {"k1", null, null}, merge.insertParams());
    }
}
