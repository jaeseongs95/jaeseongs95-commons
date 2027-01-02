// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.relational.core.dialect.LockClause;
import org.springframework.data.relational.core.sql.Column;
import org.springframework.data.relational.core.sql.LockMode;
import org.springframework.data.relational.core.sql.LockOptions;
import org.springframework.data.relational.core.sql.Select;
import org.springframework.data.relational.core.sql.StatementBuilder;
import org.springframework.data.relational.core.sql.Table;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Cases: the lock of the hand-written locking query is the lock Spring Data writes for {@code PESSIMISTIC_WRITE}, which the repositories' derived queries use. On PostgreSQL Spring Data also names the
 * table ({@code OF item}), which locks the same rows in a query of one table. A Spring Data version that spells a lock differently fails here.
 */
@VeridgerKind("UNIT")
class LockClauseContrastTest {
    private static LockClause springLock(DatabaseProduct product) {
        return product.dialect().lock();
    }

    private static String springClause(DatabaseProduct product) {
        Table table = Table.create("item");
        Select select = StatementBuilder.select(Column.create("revision", table)).from(table).build();
        return springLock(product).getLock(new LockOptions(LockMode.PESSIMISTIC_WRITE, select.getFrom()));
    }

    private static String locked(DatabaseProduct product) {
        return product.dialect().lockedSelect("revision", "item", "WHERE id = ?");
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0777")
    @EnumSource(names = {"H2", "ORACLE", "DB2", "MARIADB", "MYSQL"})
    void theLockAtTheEndIsSpringDatasLock(DatabaseProduct product) {
        assertEquals(LockClause.Position.AFTER_ORDER_BY, springLock(product).getClausePosition());
        assertEquals("SELECT revision FROM item WHERE id = ? " + springClause(product), locked(product));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0778")
    @EnumSource(names = "SQLSERVER")
    void theHintAfterTheTableIsSpringDatasLock(DatabaseProduct product) {
        assertEquals(LockClause.Position.AFTER_FROM_TABLE, springLock(product).getClausePosition());
        assertEquals("SELECT revision FROM item " + springClause(product) + " WHERE id = ?", locked(product));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0779")
    @EnumSource(names = "POSTGRESQL")
    void onlySpringDataNamesTheTableOnPostgreSql(DatabaseProduct product) {
        assertEquals("SELECT revision FROM item WHERE id = ? FOR UPDATE", locked(product));
        assertEquals("FOR UPDATE OF item", springClause(product));
    }
}
