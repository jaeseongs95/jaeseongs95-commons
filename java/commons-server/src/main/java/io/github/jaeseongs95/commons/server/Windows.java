// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Duration;
import java.util.Objects;

/** The one check of the number and the window that the attempt limits are made with. */
final class Windows {
    private Windows() {
    }

    /** The window in nanoseconds, once the number allowed and the window are usable. */
    static long nanos(int allowed, Duration window) {
        Objects.requireNonNull(window, "window");
        if (allowed < 1) {
            throw new IllegalArgumentException("allowed must be at least 1: " + allowed);
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be strictly positive: " + window);
        }
        try {
            return window.toNanos();
        } catch (ArithmeticException tooLong) {
            throw new IllegalArgumentException("window is too long: " + window, tooLong);
        }
    }
}
