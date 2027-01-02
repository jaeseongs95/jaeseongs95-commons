// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

/** Cases: a statement is assembled from its pieces; its parameter names keep ASCII digits in any locale; the row limit is the database's. */
@VeridgerKind("UNIT")
class SqlStatementTest {
    private HikariDataSource pool;
    private ConnectedDialect database;

    @BeforeEach
    void openPool() {
        pool = new HikariDataSource();
        pool.setPoolName("sql-stmt-" + UUID.randomUUID());
        pool.setJdbcUrl("jdbc:h2:mem:sql_stmt_" + UUID.randomUUID());
        pool.setUsername("sa");
        pool.setMaximumPoolSize(2);
        database = new ConnectedDialect(pool);
    }

    @AfterEach
    void closePool() {
        pool.close();
    }

    /** The alternatives of a group are positional; an empty group cannot match any row. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0806")
    void assemblesTheAlternativesOfAGroup() {
        assertEquals("SELECT (1 = 0)", database.query("SELECT ").orGroup("event = ?", 0).build());
        assertEquals("SELECT (event = ? OR event = ?)", database.query("SELECT ").orGroup("event = ?", 2).build());
    }

    /** A parameter name has the digits 0 to 9 also where the user's locale writes numbers in others. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0807")
    @ResourceLock(Resources.LOCALE)
    void eachPairOfAGroupHasItsOwnParametersWhateverDigitsTheLocaleWrites() {
        Locale previous = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            assertEquals("SELECT * FROM prompt WHERE ((host = :host0 AND session_id = :session0) OR (host = :host1 AND session_id = :session1)) AND text LIKE :pattern "
                            + "ORDER BY received_at DESC FETCH FIRST :limit ROWS ONLY",
                    database.query("SELECT * FROM prompt WHERE ").orGroup("(host = :host%1$d AND session_id = :session%1$d)", 2)
                            .and("text LIKE :pattern").orderBy("received_at DESC").limit(":limit"));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0808")
    void addsTheDialectLimitToAStatementAndToASubquery() {
        assertEquals("SELECT id FROM item ORDER BY id FETCH FIRST :count ROWS ONLY", database.applyLimit("SELECT id FROM item ORDER BY id", ":count"));
        assertEquals("DELETE FROM item WHERE id IN (SELECT id FROM item FETCH FIRST ? ROWS ONLY)",
                database.limitedSubquery("DELETE FROM item WHERE id IN (", "SELECT id FROM item", ")"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0809")
    void rejectsNegativeOrGroupCountAndNullClauses() {
        assertThrows(IllegalArgumentException.class, () -> database.query("SELECT ").orGroup("event = ?", -1));
        assertThrows(IllegalArgumentException.class, () -> database.query("SELECT ").orGroup(nullValue(), 1));
        assertThrows(IllegalArgumentException.class, () -> database.query("SELECT * FROM t WHERE 1 = 1").and(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> database.query("SELECT * FROM t").orderBy(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> database.query("SELECT * FROM t").limit(nullValue()));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }
}
