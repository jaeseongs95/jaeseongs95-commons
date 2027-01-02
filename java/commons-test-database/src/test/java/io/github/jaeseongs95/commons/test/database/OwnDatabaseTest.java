// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The address of a database made beside the configured one. */
@VeridgerKind("UNIT")
class OwnDatabaseTest {
    // TODO-CASE URL의 DB 이름만 바꾸고 선택 사항은 그대로 두며 알 수 없는 형식은 바꾸지 않음
    @Test
    void onlyTheDatabaseOfTheUrlIsReplaced() {
        assertEquals(Optional.of("jdbc:mariadb://h:3306/x?sslMode=verify-full&ca=/p/a.pem"),
                OwnDatabases.withDatabase("jdbc:mariadb://h:3306/db?sslMode=verify-full&ca=/p/a.pem", "x"));
        assertEquals(Optional.of("jdbc:sqlserver://h:1433;encrypt=true;databaseName=x;user=u"),
                OwnDatabases.withDatabase("jdbc:sqlserver://h:1433;encrypt=true;databaseName=db;user=u", "x"));
        assertEquals(Optional.empty(), OwnDatabases.withDatabase("jdbc:oracle:thin:@//h:1521/db", "x"));
    }
}
