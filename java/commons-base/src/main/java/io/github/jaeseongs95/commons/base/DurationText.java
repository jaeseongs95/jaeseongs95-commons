// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Duration;

/** The text of a time span as a person writes it in a setting. */
public final class DurationText {
    private static final long MINUTE = 60;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;

    private DurationText() {
    }

    /**
     * The span in whole seconds, written in the largest unit that divides it exactly: {@code d}, {@code h}, {@code m} or {@code s}. A fraction of a second is left out (the
     * span is rounded down to its whole seconds); zero and a negative span are written in seconds.
     *
     * @param duration the span
     * @return its text, such as {@code 2d} or {@code 90s}
     * @throws NullPointerException when {@code duration} is {@code null}
     */
    public static String format(Duration duration) {
        long seconds = duration.getSeconds();
        if (seconds > 0 && seconds % DAY == 0) {
            return seconds / DAY + "d";
        }
        if (seconds > 0 && seconds % HOUR == 0) {
            return seconds / HOUR + "h";
        }
        if (seconds > 0 && seconds % MINUTE == 0) {
            return seconds / MINUTE + "m";
        }
        return seconds + "s";
    }
}
