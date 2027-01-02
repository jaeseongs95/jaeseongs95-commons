// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** Which product a test of {@link EnabledOnDatabase} and {@link DisabledOnDatabase} runs on. */
@VeridgerKind("UNIT")
class DatabaseProductConditionTest {
    @EnabledOnDatabase(value = DatabaseProduct.ORACLE, reason = "only there")
    @DisabledOnDatabase(value = DatabaseProduct.DB2, reason = "not there")
    private static final class Marked {
    }

    // TODO-CASE 제품 조건은 해당 없는 제품에서 이유와 함께 disabled
    @Test
    void aProductWithNothingToTestIsReportedDisabledWithTheReason() {
        EnabledOnDatabase enabled = Marked.class.getAnnotation(EnabledOnDatabase.class);
        DisabledOnDatabase disabled = Marked.class.getAnnotation(DisabledOnDatabase.class);

        assertFalse(DatabaseProductCondition.evaluate(DatabaseProduct.ORACLE, enabled, null).isDisabled());
        assertTrue(DatabaseProductCondition.evaluate(DatabaseProduct.H2, enabled, null).getReason().orElseThrow().contains("only there"));
        assertTrue(DatabaseProductCondition.evaluate(DatabaseProduct.H2, enabled, null).isDisabled());
        assertTrue(DatabaseProductCondition.evaluate(DatabaseProduct.DB2, null, disabled).isDisabled());
        assertFalse(DatabaseProductCondition.evaluate(DatabaseProduct.H2, null, disabled).isDisabled());
    }
}
