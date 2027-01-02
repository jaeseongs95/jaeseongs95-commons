// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.Collection;
import java.util.StringJoiner;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The check that an account may read its tables, for the start of an application: a statement that reads no row, which the database refuses where it refuses the read. */
public final class ReadProbes {
    private ReadProbes() {
    }

    /**
     * Reads no row of each table in one statement ({@code UNION ALL}), one round trip. Every name is checked before anything is sent.
     *
     * @param jdbc the client of the account that is checked
     * @param tables at least one table, each with or without its schema
     * @throws IllegalArgumentException if there is no table or a name is no table name
     * @throws org.springframework.dao.DataAccessException if the database refuses the read of one of them
     */
    public static void require(JdbcClient jdbc, Collection<@Untainted String> tables) {
        if (tables.isEmpty()) {
            throw new IllegalArgumentException("At least one table is required.");
        }
        StringJoiner sql = new StringJoiner(" UNION ALL ");
        for (@Untainted String table : tables) {
            sql.add("SELECT COUNT(*) FROM " + Statements.requireTable(table) + " WHERE 1 = 0");
        }
        jdbc.sql(sql.toString()).query(Long.class).list();
    }
}
