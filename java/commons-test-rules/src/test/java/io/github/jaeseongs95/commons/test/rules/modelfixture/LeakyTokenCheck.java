// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.modelfixture;

/** What a class with a secret must never do: compare it with {@code String.equals}. */
public final class LeakyTokenCheck {

    private final String expected;

    public LeakyTokenCheck(String expected) {
        this.expected = expected;
    }

    public boolean test(String presented) {
        return expected.equals(presented);
    }
}
