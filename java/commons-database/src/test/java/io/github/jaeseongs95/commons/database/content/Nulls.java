// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import org.jspecify.annotations.NullUnmarked;

/** A null where a signature forbids it, for the tests of the refusals. */
@NullUnmarked
final class Nulls {

    private Nulls() {
    }

    static <T> T nullValue() {
        return null;
    }
}
