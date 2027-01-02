// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/** What the store types refuse before they reach a database: the data source here connects nowhere. */
@VeridgerKind("UNIT")
class StoreNamesTest {
    private static final String BAD = "a; DROP TABLE t";

    // TODO-CASE every table and column name of a store type is refused when it is not an identifier
    @Test
    void aNameThatIsNoIdentifierIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new SingleUseRows.Table(BAD, "k", "o", "e"));
        assertThrows(IllegalArgumentException.class, () -> new SingleUseRows.Table("t", "k", BAD, "e"));
        assertThrows(IllegalArgumentException.class, () -> new TokenFamilies.Family("f", "i", "c", "e", "t", "r", "b", BAD));
        assertThrows(IllegalArgumentException.class, () -> new TokenFamilies.Token("t", "h", BAD, "i", "r"));
        assertThrows(IllegalArgumentException.class, () -> new SignatureCounters.Table("t", "i", BAD, "u"));
        assertThrows(IllegalArgumentException.class, () -> new SignatureCounters.Revocations(BAD, "i"));
        assertThrows(IllegalArgumentException.class, () -> new ChunkedUploads.Table("t", "i", "b", "s", "n", "sb", "rb", "l", "k", "d", "e", BAD));
        assertThrows(IllegalArgumentException.class, () -> new ByteQuota.Table("t", "i", "r", BAD, "k"));
        assertThrows(IllegalArgumentException.class, () -> new ReceiptRows.Table("t", "a", "k", BAD));
    }

    // TODO-CASE a use that would leave the row open, and a receipt without its key, are refused without a statement
    @Test
    void aCallThatCannotKeepItsPromiseIsRefused() {
        SimpleDriverDataSource nowhere = new SimpleDriverDataSource();
        JdbcClient jdbc = JdbcClient.create(nowhere);
        ConnectedDialect dialect = new ConnectedDialect(nowhere);
        SingleUseRows rows = new SingleUseRows(jdbc, dialect, new UtcTimestampColumns(new Timestamps(ChronoUnit.MILLIS)),
                new SingleUseRows.Table("codes", "code_hash", "used_at", "expires_at"));
        assertThrows(IllegalArgumentException.class, () -> rows.spend("key", Instant.EPOCH, Map.of(), Map.of("family_id", "f")));
        ReceiptRows receipts = new ReceiptRows(jdbc, new JdbcTemplate(nowhere), dialect, new ReceiptRows.Table("receipts", "author_id", "operation_key", "response"));
        assertThrows(IllegalArgumentException.class, () -> receipts.reserve(Map.of("author_id", "a")));
        assertThrows(IllegalArgumentException.class, () -> receipts.find("a", "k", List.of(), (row, _) -> row.getString(1)));
    }
}
