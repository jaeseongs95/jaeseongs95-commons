// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DefaultTestDatabaseProfile;
import io.github.jaeseongs95.commons.test.database.TestDatabaseSettings;
import io.github.jaeseongs95.commons.test.database.TestDatabases;

class MemoryTest {
    @Test
    void leasesAnH2MemoryDatabase() {
        TestDatabaseSettings settings = new TestDatabaseSettings("jdbc:h2:mem:e2e", "sa", null, null, Optional.empty(), Optional.empty());
        try (TestDatabases databases = new TestDatabases(new DefaultTestDatabaseProfile(), settings); DatabaseLease lease = databases.newDatabase()) {
            assertEquals(1, JdbcClient.create(lease.owner()).sql("SELECT 1").query(Integer.class).single());
        }
    }
}
