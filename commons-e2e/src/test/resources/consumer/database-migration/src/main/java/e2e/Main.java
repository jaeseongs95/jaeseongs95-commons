// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.Set;

import io.github.jaeseongs95.commons.migration.HistoryMigrator;
import io.github.jaeseongs95.commons.migration.MigrationScript;
import io.github.jaeseongs95.commons.migration.MigrationTarget;

public final class Main {
    public static void main(String[] args) throws SQLException {
        MigrationTarget target = new MigrationTarget("app", "schema_history", "db/main");
        HistoryMigrator migrator = new HistoryMigrator(Clock.systemUTC(), "the consumer", Set.of());
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:e2e")) {
            System.out.println("e2e.applied=" + migrator.run(connection, target, MigrationScript.load(target.location())));
            System.out.println("e2e.applied.again=" + migrator.run(connection, target, MigrationScript.load(target.location())));
            try (Statement statement = connection.createStatement()) {
                try (ResultSet history = statement.executeQuery("SELECT version, attempt, script, outcome FROM app.schema_history ORDER BY version, attempt")) {
                    while (history.next()) {
                        System.out.println("e2e.history=" + history.getLong(1) + " " + history.getInt(2) + " " + history.getString(3) + " " + history.getString(4));
                    }
                }
                statement.executeUpdate("INSERT INTO app.note (id, body) VALUES (1, 'migrated')");
                try (ResultSet note = statement.executeQuery("SELECT body FROM app.note WHERE id = 1")) {
                    note.next();
                    System.out.println("e2e.note=" + note.getString(1));
                }
            }
        }
    }
}
