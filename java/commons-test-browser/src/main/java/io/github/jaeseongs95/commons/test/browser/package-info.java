// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * Test support that drives a headless browser: {@link io.github.jaeseongs95.commons.test.browser.DevToolsBrowser} drives Chrome, Chromium or Edge over the DevTools protocol,
 * {@link io.github.jaeseongs95.commons.test.browser.FirefoxBrowser} drives Firefox over WebDriver BiDi, and {@link io.github.jaeseongs95.commons.test.browser.HeadlessBrowser}
 * finds and runs the program. A machine without the browser fails the test; only a method whose name ends in {@code OrSkip} skips it.
 */
@NullMarked
package io.github.jaeseongs95.commons.test.browser;

import org.jspecify.annotations.NullMarked;
