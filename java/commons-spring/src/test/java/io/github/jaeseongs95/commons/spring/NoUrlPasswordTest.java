// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;

class NoUrlPasswordTest {
    private final ConstraintValidator<NoUrlPassword, String> validator = new NoUrlPassword.Check();
    private final ConstraintValidatorContext context = (ConstraintValidatorContext) Proxy.newProxyInstance(
            ConstraintValidatorContext.class.getClassLoader(),
            new Class<?>[] {ConstraintValidatorContext.class},
            (_, method, _) -> switch (method.getName()) {
                case "toString" -> "stub";
                case "hashCode" -> 0;
                case "equals" -> false;
                default -> null;
            });

    @Test
    void acceptsNullAndPasswordFreeUrlsAndRejectsEmbeddedPasswords() {
        assertTrue(validator.isValid(null, context));
        assertTrue(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?sslmode=verify-full", context));
        assertTrue(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?trustStorePassword=ok", context));

        assertFalse(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?password=secret", context));
        assertFalse(validator.isValid("jdbc:postgresql://user:secret@127.0.0.1:5432/app", context));
        assertFalse(validator.isValid("jdbc:oracle:thin:user/secret@//127.0.0.1:1521/pdb", context));
    }
}
