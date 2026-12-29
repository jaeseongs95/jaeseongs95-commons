// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NoUrlPasswordTest {
    private final NoUrlPassword.Check validator = new NoUrlPassword.Check();

    @Test
    void acceptsNullAndPasswordFreeUrlsAndRejectsEmbeddedPasswords() {
        assertTrue(validator.isValid(null, null));
        assertTrue(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?sslmode=verify-full", null));
        assertTrue(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?trustStorePassword=ok", null));

        assertFalse(validator.isValid("jdbc:postgresql://127.0.0.1:5432/app?password=secret", null));
        assertFalse(validator.isValid("jdbc:postgresql://user:secret@127.0.0.1:5432/app", null));
        assertFalse(validator.isValid("jdbc:oracle:thin:user/secret@//127.0.0.1:1521/pdb", null));
    }
}
