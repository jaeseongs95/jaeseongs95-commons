// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.convert.support.GenericConversionService;
import org.springframework.jdbc.support.JdbcUtils;
import org.veridger.adapter.junit5.VeridgerCase;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestSql;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the driver of the run's database hands over for a timestamp column, read as Spring Data JDBC reads it, becomes the instant that was written. */
@VeridgerKind("INT")
@DatabaseTest
class UtcTimestampColumnsDatabaseTest {
    @Test
    @VeridgerCase("CF-TC-INT-0063")
    void anInstantReadsBackEqualThroughWhatTheDriverHandsOver(DatabaseLease lease) throws SQLException {
        // The precision of the columns of the commons column types.
        Timestamps millis = new Timestamps(ChronoUnit.MILLIS);
        UtcTimestampColumns columns = new UtcTimestampColumns(millis);
        GenericConversionService reading = new GenericConversionService();
        for (Converter<?, ?> converter : UtcTimestampColumns.converters(millis)) {
            reading.addConverter(converter);
        }
        Instant moment = Instant.parse("2026-03-08T02:30:00.123Z");
        String table = "instants_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection connection = TestSql.connect(lease.owner()); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (at_time " + lease.product().columnTypes().timestampType() + " NOT NULL)");
            try {
                try (PreparedStatement insert = connection.prepareStatement("INSERT INTO " + table + " (at_time) VALUES (?)")) {
                    insert.setObject(1, columns.column(moment));
                    insert.executeUpdate();
                }
                try (ResultSet row = statement.executeQuery("SELECT at_time FROM " + table)) {
                    row.next();
                    Object handedOver = Objects.requireNonNull(JdbcUtils.getResultSetValue(row, 1));
                    assertTrue(handedOver instanceof Timestamp || handedOver instanceof LocalDateTime, handedOver.getClass().getName());
                    assertEquals(moment, reading.convert(handedOver, Instant.class), handedOver.getClass().getName());
                    assertEquals(moment, columns.presentInstant(row, "at_time"));
                }
            } finally {
                statement.execute("DROP TABLE " + table);
            }
        }
    }
}
