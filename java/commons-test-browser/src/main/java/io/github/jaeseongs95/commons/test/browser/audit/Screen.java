// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import org.jspecify.annotations.Nullable;

/**
 * A screen to walk.
 *
 * @param name the name of the screen, by which findings tell it; no two screens of a walk have the same
 * @param group what the screens have in common that are forms of one page, such as the pages and orders of a list. What is opened
 *        in them leads to the same states, which one runner then looks at once ({@link PageWalk#share})
 * @param signIn signs a fresh page in, or null for the screen as a visitor sees it who is not signed in. A page of the walk
 *        stays signed in for the screens that have the same instance here, so screens of one session share one instance
 * @param reach brings the page to the screen: opens its address, or does what leads to it, such as sending a form, and waits
 *        until the page has drawn it. It runs again whenever the walk has to start the screen over
 * @param expectedErrors accepts the errors that the screen makes on purpose, such as that of the answer with status 500 of an
 *        error page: a violation of the content security policy, an uncaught exception or a console error that it accepts, as
 *        the browser tells it, is no finding of this screen. A screen at which none of them comes up is no finding either
 */
public record Screen(String name, String group, @Nullable Consumer<DevToolsBrowser> signIn, Consumer<DevToolsBrowser> reach,
        Predicate<String> expectedErrors) {

    /**
     * Validates.
     *
     * @throws NullPointerException when {@code name}, {@code group}, {@code reach} or {@code expectedErrors} is null
     */
    public Screen {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(reach, "reach");
        Objects.requireNonNull(expectedErrors, "expectedErrors");
    }

    /**
     * A screen that makes no error on purpose.
     *
     * @param name as for the record
     * @param group as for the record
     * @param signIn as for the record
     * @param reach as for the record
     */
    public Screen(String name, String group, @Nullable Consumer<DevToolsBrowser> signIn, Consumer<DevToolsBrowser> reach) {
        this(name, group, signIn, reach, _ -> false);
    }

    /**
     * A screen that is no form of another one and makes no error on purpose.
     *
     * @param name as for the record, also the group
     * @param signIn as for the record
     * @param reach as for the record
     */
    public Screen(String name, @Nullable Consumer<DevToolsBrowser> signIn, Consumer<DevToolsBrowser> reach) {
        this(name, name, signIn, reach);
    }

    /**
     * This screen with other errors that it makes on purpose.
     *
     * @param errors {@code expectedErrors} of the record, in place of those the screen has
     * @return the changed copy
     */
    public Screen expecting(Predicate<String> errors) {
        return new Screen(name, group, signIn, reach, errors);
    }
}
