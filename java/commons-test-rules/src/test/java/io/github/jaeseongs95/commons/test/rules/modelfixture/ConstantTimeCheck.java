// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.modelfixture;

import java.security.MessageDigest;

/** One comparison that takes the same time for every content. */
public final class ConstantTimeCheck {

    private final byte[] expected;

    public ConstantTimeCheck(byte[] expected) {
        this.expected = expected.clone();
    }

    public boolean test(byte[] presented) {
        return MessageDigest.isEqual(expected, presented);
    }
}
