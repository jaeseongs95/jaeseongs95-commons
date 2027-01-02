// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.Objects;
import java.util.function.Consumer;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import org.jspecify.annotations.Nullable;

/**
 * A screen to walk.
 *
 * @param name the name of the screen, by which findings tell it; no two screens of a walk have the same
 * @param signIn signs a fresh page in, or null for the screen as a visitor sees it who is not signed in. A page of the walk
 *        stays signed in for the screens that have the same instance here, so screens of one session share one instance
 * @param reach brings the page to the screen: opens its address, or does what leads to it, such as sending a form, and waits
 *        until the page has drawn it. It runs again whenever the walk has to start the screen over
 */
public record Screen(String name, @Nullable Consumer<DevToolsBrowser> signIn, Consumer<DevToolsBrowser> reach) {

    /**
     * Validates.
     *
     * @throws NullPointerException when {@code name} or {@code reach} is null
     */
    public Screen {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(reach, "reach");
    }
}
