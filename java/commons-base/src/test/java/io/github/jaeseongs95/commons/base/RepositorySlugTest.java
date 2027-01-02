// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The form {@code owner/name} of a repository. */
@VeridgerKind("UNIT")
class RepositorySlugTest {
    static final List<String> VALID = List.of("owner/repo", "Owner-1/repo_2.x", "a/b", "o/.github",
            "o".repeat(100) + "/" + "r".repeat(100));

    static final List<String> INVALID = List.of("owner", "owner/", "/repo", "a/b/c", "owner/repo name",
            "owner/..", "../repo", "../..", "./.", "owner/.", "./repo", "owner/re..po", "https://github.com/a/b", "owner\\repo",
            "owner/repo?x=1", "owner/%2e%2e", "o".repeat(101) + "/repo",
            "owner/" + "r".repeat(101), " owner/repo", "owner/repo ");

    // TODO-CASE A repository of the form owner/name with plain characters is accepted and given back.
    @ParameterizedTest
    @FieldSource("VALID")
    void acceptsPlainRepositories(String repository) {
        assertTrue(RepositorySlug.isValid(repository));
        assertEquals(repository, RepositorySlug.require(repository));
    }

    // TODO-CASE Parts of dots, other shapes and other characters are refused without repeating the value.
    @ParameterizedTest
    @FieldSource("INVALID")
    void refusesOtherForms(String repository) {
        assertFalse(RepositorySlug.isValid(repository));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> RepositorySlug.require(repository));
        assertEquals("the repository must have the form owner/name", refused.getMessage());
    }

    // TODO-CASE A missing, empty or overlong value is no repository.
    @Test
    void refusesMissingAndOverlong() {
        assertFalse(RepositorySlug.isValid(null));
        assertFalse(RepositorySlug.isValid(""));
        assertTrue(RepositorySlug.isValid("o/" + "r".repeat(100)));
        assertFalse(RepositorySlug.isValid("o/" + "r".repeat(101)));
    }
}
