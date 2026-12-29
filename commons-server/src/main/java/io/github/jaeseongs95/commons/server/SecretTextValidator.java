// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SecretValue;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Checks {@link SecretText}: the characters of the secret are revealed for this check only and cleared at its end. */
public final class SecretTextValidator implements ConstraintValidator<SecretText, SecretValue> {
    /** Creates a validator instance for {@link SecretText}. */
    public SecretTextValidator() {
    }

    @Override
    public boolean isValid(@Nullable SecretValue value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        char[] characters = value.reveal();
        try {
            if (characters.length < 1) {
                return false;
            }
            for (char character : characters) {
                if (Character.getType(character) == Character.CONTROL) {
                    return false;
                }
            }
            return true;
        } finally {
            SecretValue.clear(characters);
        }
    }
}
