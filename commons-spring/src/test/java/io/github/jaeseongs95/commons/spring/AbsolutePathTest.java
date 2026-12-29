// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AbsolutePathTest {
    private final AbsolutePath.Check validator = new AbsolutePath.Check();

    @Test
    void acceptsNullAndAbsolutePathsAndRejectsRelativePaths(@TempDir Path tempDir) {
        assertTrue(validator.isValid(null, null));
        assertTrue(validator.isValid(tempDir.toAbsolutePath(), null));
        assertFalse(validator.isValid(Path.of("relative", "child"), null));
        assertFalse(validator.isValid(Path.of("."), null));
    }
}
