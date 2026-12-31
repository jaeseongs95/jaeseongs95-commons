// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/** Unit boundary tests for {@link SqlMerge}: null/blank validation, missing keys/values, and nullable {@code set}/{@code insertOnly} values. */
class SqlMergeUnitTest {
    @Test
    void rejectsNullOrBlankIdentifiersAndNullKeyValue() {
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("  "));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").key(nullValue(), "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").key(" ", "k"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").key("id", null));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").set(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").set("", "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").insertOnly(nullValue(), "v"));
        assertThrows(IllegalArgumentException.class, () -> SqlMerge.into("app.t").insertOnly(" ", "v"));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void requiresKeysAndUpdateValueColumns() {
        SqlMerge noKeys = SqlMerge.into("app.t").set("v", 1);
        assertThrows(IllegalStateException.class, noKeys::existsSql);
        assertThrows(IllegalStateException.class, noKeys::insertSql);
        assertThrows(IllegalStateException.class, noKeys::insertParams);
        assertThrows(IllegalStateException.class, noKeys::updateSql);
        assertThrows(IllegalStateException.class, noKeys::updateParams);

        SqlMerge keyOnly = SqlMerge.into("app.t").key("id", 1);
        assertEquals("SELECT COUNT(*) FROM app.t WHERE id = ?", keyOnly.existsSql());
        assertEquals("INSERT INTO app.t (id) VALUES (?)", keyOnly.insertSql());
        assertArrayEquals(new Object[] {1}, keyOnly.insertParams());
        assertThrows(IllegalStateException.class, keyOnly::updateSql);
        assertThrows(IllegalStateException.class, keyOnly::updateParams);
    }

    @Test
    void acceptsNullableValuesInSetAndInsertOnly() {
        SqlMerge merge = SqlMerge.into("app.t").key("id", "k1").set("note", null).insertOnly("extra", null);
        assertEquals("UPDATE app.t SET note = ? WHERE id = ?", merge.updateSql());
        assertArrayEquals(new Object[] {null, "k1"}, merge.updateParams());
        assertEquals("INSERT INTO app.t (id, note, extra) VALUES (?, ?, ?)", merge.insertSql());
        assertArrayEquals(new Object[] {"k1", null, null}, merge.insertParams());
    }
}
