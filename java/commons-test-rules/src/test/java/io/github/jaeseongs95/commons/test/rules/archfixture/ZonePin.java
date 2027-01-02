// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.archfixture;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** What a program calls first in the sample of the rule about main methods. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ZonePin {

    public static void pin() {
        // nothing: the rule looks for the call only
    }
}
