// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** A plain absolute path needs no quoting or escaping wherever it is written. */
@VeridgerKind("UNIT")
class PathFormsTest {
    private static final Path ROOT = Path.of(".").toAbsolutePath().getRoot();

    // TODO-CASE an absolute path of letters, marks, digits and the plain signs is plain, however long
    @ParameterizedTest
    @ValueSource(strings = {"veridger", "data-1", "a.b_c+d", "Program(x86)", "\uD55C\uAE00", "cafe\u0301", "..."})
    void plainNames(String name) {
        assertTrue(PathForms.isPlainAbsolute(ROOT.resolve("opt").resolve(name)));
    }

    // TODO-CASE a blank, a sign that a file or a shell reads as syntax, an invisible character and the names that leave a folder are not plain
    @ParameterizedTest
    @ValueSource(strings = {"bad space", "a%b", "$a", "a'b", "a&b", "a;b", "a=b", "a,b", "a#b", "{a}", "a\u200Bb", "a\u202Eb", ".", ".."})
    void otherNames(String name) {
        assertFalse(PathForms.isPlainAbsolute(ROOT.resolve("opt").resolve(name)));
        assertFalse(PathForms.isPlainAbsolute(ROOT.resolve(name).resolve("opt")));
    }

    // TODO-CASE a relative path and a root alone are not plain absolute paths, and no length limits one
    @Test
    void aRelativePathAndARootAreNot() {
        assertFalse(PathForms.isPlainAbsolute(Path.of("relative", "path")));
        assertFalse(PathForms.isPlainAbsolute(ROOT));
        assertTrue(PathForms.isPlainAbsolute(ROOT.resolve("a".repeat(201))));
    }
}
