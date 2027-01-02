// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * How a browser of the tests is found and how long it is waited for. There are no defaults: the consuming project states them once.
 *
 * @param executables the places where the browser may be, looked at in this order. An entry that is not a clean absolute local path of the host (such as one of another operating
 *     system) is passed over, so one list serves every system and no entry is ever resolved against the current folder
 * @param stuck how long to wait for one thing of the browser (its start, the answer to a call, something a page draws, its end) before it is taken to be stuck. It is no measure of
 *     speed: every wait ends as soon as what it waits for has come
 * @param lifetime how long the browser may run at all: it ends only a browser that nobody ends any more, so it is longer than the longest run that uses the browser
 * @param endWait how long the processes of a browser that ends are waited for, before and after they are killed
 */
public record BrowserSettings(List<String> executables, Duration stuck, Duration lifetime, Duration endWait) {

    /**
     * Validates and copies.
     *
     * @throws NullPointerException when a component or an entry of {@code executables} is null
     * @throws IllegalArgumentException when {@code executables} is empty or a duration is not strictly positive
     */
    public BrowserSettings {
        executables = List.copyOf(executables);
        if (executables.isEmpty()) {
            throw new IllegalArgumentException("A browser needs a place to be looked for.");
        }
        requirePositive(stuck, "stuck");
        requirePositive(lifetime, "lifetime");
        requirePositive(endWait, "endWait");
    }

    private static void requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("The " + name + " is not positive: " + value);
        }
    }
}
