// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.util.List;

/** What a stand-in kept while the code under test ran, told when the stand-in is closed. */
final class Failures {
    private Failures() {
    }

    /** Throws when there is a failure: the first is the cause, the others are suppressed. */
    static void report(String what, List<Throwable> failures) {
        if (failures.isEmpty()) {
            return;
        }
        AssertionError error = new AssertionError(what + " failed: " + failures.getFirst(), failures.getFirst());
        failures.stream().skip(1).forEach(error::addSuppressed);
        throw error;
    }
}
