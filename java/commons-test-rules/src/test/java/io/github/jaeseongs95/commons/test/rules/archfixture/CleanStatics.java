// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.archfixture;

import java.util.function.IntSupplier;

/** A static field that is final, as it should be. */
public final class CleanStatics implements IntSupplier {

    private static final int LIMIT = Integer.parseInt("5");

    @Override
    public int getAsInt() {
        return LIMIT;
    }
}
