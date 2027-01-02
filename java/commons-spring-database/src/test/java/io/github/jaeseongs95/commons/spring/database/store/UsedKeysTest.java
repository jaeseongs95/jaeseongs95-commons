// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.temporal.ChronoUnit;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/** The names of the table are checked when the store is made. */
@VeridgerKind("SEC")
class UsedKeysTest {
    private static UsedKeys store(UsedKeys.Table table) {
        JdbcDataSource unused = new JdbcDataSource();
        JdbcTemplate template = new JdbcTemplate(unused);
        return new UsedKeys(JdbcClient.create(template), template, new ConnectedDialect(unused), new UtcTimestampColumns(new Timestamps(ChronoUnit.MICROS)), table);
    }

    // TODO-CASE a table or column name that is no identifier, and a column named twice, are refused when the store is made
    @Test
    void namesAreCheckedWhenTheStoreIsMade() {
        assertThat(store(new UsedKeys.Table("app.used", "a", "b", "c", "d"))).isNotNull();
        for (UsedKeys.Table table : new UsedKeys.Table[] {
                new UsedKeys.Table("used; DROP TABLE x", "a", "b", "c", "d"),
                new UsedKeys.Table("used", "a b", "b", "c", "d"),
                new UsedKeys.Table("used", "a", "b)", "c", "d"),
                new UsedKeys.Table("used", "a", "b", "c--", "d"),
                new UsedKeys.Table("used", "a", "b", "c", ""),
                new UsedKeys.Table("used", "a", "a", "c", "d")}) {
            assertThatThrownBy(() -> store(table)).as("%s", table).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
