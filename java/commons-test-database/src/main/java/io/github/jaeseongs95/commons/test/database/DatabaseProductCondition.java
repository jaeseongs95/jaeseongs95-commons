// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.util.Arrays;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** What {@link EnabledOnDatabase} and {@link DisabledOnDatabase} decide. */
final class DatabaseProductCondition implements ExecutionCondition {
    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        var enabled = AnnotationSupport.findAnnotation(context.getElement(), EnabledOnDatabase.class);
        var disabled = AnnotationSupport.findAnnotation(context.getElement(), DisabledOnDatabase.class);
        if (enabled.isEmpty() && disabled.isEmpty()) {
            return ConditionEvaluationResult.enabled("no condition on the database product");
        }
        return evaluate(DatabaseProduct.ofJdbcUrl(TestDatabases.shared().settings().url()), enabled.orElse(null), disabled.orElse(null));
    }

    static ConditionEvaluationResult evaluate(DatabaseProduct product, @Nullable EnabledOnDatabase enabled,
            @Nullable DisabledOnDatabase disabled) {
        if (enabled != null && !Arrays.asList(enabled.value()).contains(product)) {
            return ConditionEvaluationResult.disabled("not a test of " + product + ": " + enabled.reason());
        }
        if (disabled != null && Arrays.asList(disabled.value()).contains(product)) {
            return ConditionEvaluationResult.disabled("not a test of " + product + ": " + disabled.reason());
        }
        return ConditionEvaluationResult.enabled("a test of " + product);
    }
}
