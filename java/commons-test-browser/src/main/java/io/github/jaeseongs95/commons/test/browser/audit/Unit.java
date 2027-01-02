// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

/**
 * What one page of the browser walks at a time: one screen in one window.
 *
 * @param screen the name of the screen
 * @param window the window
 */
public record Unit(String screen, Window window) {
}
