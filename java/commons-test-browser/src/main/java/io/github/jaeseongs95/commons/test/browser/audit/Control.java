// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

/**
 * A control that the walk saw on a screen, on or off.
 *
 * @param screen the name of the screen
 * @param name the name of the control, with every number in it written as {@code #}
 */
public record Control(String screen, String name) {
}
