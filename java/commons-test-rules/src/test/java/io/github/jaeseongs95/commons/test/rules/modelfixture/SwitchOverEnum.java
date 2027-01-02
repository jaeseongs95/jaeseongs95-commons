// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.modelfixture;

/** An interface with a switch over an enum, for which the compiler makes a class of its own. */
public interface SwitchOverEnum {

    /** The sign of a side. */
    default int sign(Side side) {
        switch (side) {
            case LEFT:
                return -1;
            default:
                return 1;
        }
    }
}
