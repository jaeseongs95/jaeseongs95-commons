// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** The URL the database of the tests is made through on MariaDB and MySQL names the server alone and keeps the connection's options. This class needs no database. */
@VeridgerKind("UNIT")
class TestDatabaseServerUrlTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0011")
    void theDatabaseNameIsTakenOffAndTheOptionsAreKept() {
        assertEquals("jdbc:mariadb://h:3306/", TestDatabase.serverUrl("jdbc:mariadb://h:3306/db"));
        assertEquals("jdbc:mysql://h:3306/?sslMode=REQUIRED&x=1", TestDatabase.serverUrl("jdbc:mysql://h:3306/db?sslMode=REQUIRED&x=1"));
        assertEquals("jdbc:mariadb://h:3306/?serverSslCert=/path/ca.pem", TestDatabase.serverUrl("jdbc:mariadb://h:3306/db?serverSslCert=/path/ca.pem"));
        assertEquals("jdbc:mariadb://h:3306/", TestDatabase.serverUrl("jdbc:mariadb://h:3306"));
        assertEquals("jdbc:mysql://h:3306/?sslMode=REQUIRED", TestDatabase.serverUrl("jdbc:mysql://h:3306?sslMode=REQUIRED"));
        assertEquals("jdbc:mariadb://h:3306/?serverSslCert=/path/ca.pem", TestDatabase.serverUrl("jdbc:mariadb://h:3306?serverSslCert=/path/ca.pem"));
    }
}
