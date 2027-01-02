// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.data.relational.core.mapping.event.BeforeConvertCallback;

/**
 * Validates every aggregate that Spring Data JDBC is about to insert or update, whichever repository method writes it. An application declares it as a bean; a write that
 * does not go through an aggregate, such as a {@code @Query}, is not seen by it.
 */
public class ValidatingBeforeConvert implements BeforeConvertCallback<Object> {
    private final Supplier<Validator> validator;
    private final Function<Set<ConstraintViolation<Object>>, RuntimeException> refusal;

    /**
     * A callback of one validator and one kind of failure.
     *
     * @param validator gives the validator; asked at every write, so that a context can be made before its validator is
     * @param refusal makes the failure of the violations, which is then thrown; the violations are never empty
     */
    public ValidatingBeforeConvert(Supplier<Validator> validator, Function<Set<ConstraintViolation<Object>>, RuntimeException> refusal) {
        this.validator = validator;
        this.refusal = refusal;
    }

    @Override
    public Object onBeforeConvert(Object aggregate) {
        Set<ConstraintViolation<Object>> violations = validator.get().validate(aggregate);
        if (!violations.isEmpty()) {
            throw refusal.apply(violations);
        }
        return aggregate;
    }
}
