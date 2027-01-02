// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ValidatingBeforeConvertTest {
    private record Named(@NotBlank String name) {
    }

    @AutoClose
    private final ValidatorFactory validation = Validation.buildDefaultValidatorFactory();

    // TODO-CASE a valid aggregate passes unchanged and an invalid one is refused with the failure made of its violations
    @Test
    void anInvalidAggregateIsRefusedWithTheGivenFailure() {
        IllegalArgumentException refused = new IllegalArgumentException("refused");
        StringBuilder seen = new StringBuilder();
        ValidatingBeforeConvert callback = new ValidatingBeforeConvert(validation::getValidator, violations -> {
            append(seen, violations);
            return refused;
        });
        Named valid = new Named("a");

        assertSame(valid, callback.onBeforeConvert(valid));
        assertEquals("", seen.toString());
        assertSame(refused, assertThrows(IllegalArgumentException.class, () -> callback.onBeforeConvert(new Named(" "))));
        assertEquals("name", seen.toString());
    }

    private static void append(StringBuilder seen, Set<ConstraintViolation<Object>> violations) {
        violations.forEach(violation -> seen.append(violation.getPropertyPath()));
    }
}
