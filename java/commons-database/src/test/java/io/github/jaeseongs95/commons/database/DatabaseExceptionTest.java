// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.sql.SQLTimeoutException;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The reason read from a failure's chain of causes. */
@VeridgerKind("UNIT")
class DatabaseExceptionTest {
    /** Changed requirement: an arbitrary depth limit was removed. The whole chain is read: a reason under many wrappers is still found. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0691")
    void aReasonDeepInTheChainIsFound() {
        Throwable failure = new SQLTimeoutException();
        for (int wrapper = 0; wrapper < 40; wrapper++) {
            failure = new RuntimeException(failure);
        }

        assertEquals(Optional.of(DatabaseFailure.STORE_TIMEOUT), DatabaseException.reasonOf(failure));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0692")
    void aChainThatLeadsBackIntoItselfHasNoReason() {
        RuntimeException first = new RuntimeException();
        RuntimeException second = new RuntimeException(first);
        first.initCause(second);

        assertEquals(Optional.empty(), DatabaseException.reasonOf(second));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0693")
    void deserializationRestoresNonNullEmptyDetailsMap() throws Exception {
        DatabaseException original = new DatabaseException(DatabaseFailure.STORE_PREPARING, "08006",
                DatabaseException.Effect.UNKNOWN, "preparing", null, Map.of("phase", "migrate"));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }
        DatabaseException restored;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            restored = (DatabaseException) in.readObject();
        }
        assertEquals(DatabaseFailure.STORE_PREPARING, restored.code());
        assertEquals("08006", restored.sqlState());
        assertEquals(DatabaseException.Effect.UNKNOWN, restored.effect());
        assertNotNull(restored.details());
        assertEquals(Map.of(), restored.details());
    }
}
