// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.database.EnabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** The schema of a direct connection outlives a rollback. PostgreSQL alone shows it: there a {@code search_path} set inside a transaction goes back with it. */
@VeridgerKind("INT")
@DatabaseTest
class DirectSchemaDatabaseTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0342")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the schema of a connection and its rollback are read from PostgreSQL")
    void theSchemaIsSetOnEveryConnectionAndKeptThroughARollback(DatabaseLease lease) throws SQLException {
        SimpleDriverDataSource account = lease.dataSources().direct(lease.config(1));
        String password = Objects.requireNonNull(account.getPassword(), "the test account has a password");
        String schema = "direct_" + UUID.randomUUID().toString().replace("-", "");
        DataSourceFactory factory = new DataSourceFactory(Isolation.DEFAULT,
                new DataSourceFactory.PoolSettings("direct-pool", Duration.ofSeconds(2), Duration.ofSeconds(10)));
        try (Connection keeper = account.getConnection(); Statement made = keeper.createStatement()) {
            made.execute("CREATE SCHEMA " + schema);
            try {
                DataSource source = factory.direct(Objects.requireNonNull(account.getDriver()),
                        new ConnectionSettings(Objects.requireNonNull(account.getUrl()), Objects.requireNonNull(account.getUsername()), password::toCharArray, schema,
                                new Properties()), UrlCheck.none());
                try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
                    connection.setAutoCommit(false);
                    statement.execute("SELECT 1");
                    connection.rollback();

                    //language=PostgreSQL
                    try (ResultSet current = statement.executeQuery("SELECT current_schema()")) {
                        current.next();
                        assertEquals(schema, current.getString(1));
                    }
                }
            } finally {
                made.execute("DROP SCHEMA " + schema);
            }
        }
    }
}
