// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Path;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AbsolutePathTest {
    private final ConstraintValidator<AbsolutePath, Path> validator = new AbsolutePath.Check();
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
    void acceptsNullAndAbsolutePathsAndRejectsRelativePaths(@TempDir Path tempDir) {
        assertTrue(validator.isValid(null, context));
        assertTrue(validator.isValid(tempDir.toAbsolutePath(), context));
        assertFalse(validator.isValid(Path.of("relative", "child"), context));
        assertFalse(validator.isValid(Path.of("."), context));
    }
}
