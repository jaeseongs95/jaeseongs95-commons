// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.Objects;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;

/**
 * A window in which the screens are walked.
 *
 * @param device the device that the browser says it runs on
 * @param width the width in CSS pixels
 * @param height the height in CSS pixels
 */
public record Window(DevToolsBrowser.Device device, int width, int height) {

    /**
     * Validates.
     *
     * @throws NullPointerException when {@code device} is null
     * @throws IllegalArgumentException when a size is not positive
     */
    public Window {
        Objects.requireNonNull(device, "device");
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("no window of " + width + "x" + height);
        }
    }

    /** The device and the size, such as {@code PHONE 360x800}. */
    @Override
    public String toString() {
        return device + " " + width + "x" + height;
    }
}
