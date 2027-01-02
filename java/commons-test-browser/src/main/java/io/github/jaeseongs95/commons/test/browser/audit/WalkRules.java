// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * How {@link PageWalk} tells the parts of the pages apart and what it never presses. There are no defaults: the consuming
 * project states them once. A selector is one of CSS.
 *
 * @param popups what lies over a page, such as {@code [role=dialog], [role=alertdialog], [role=menu]}
 * @param openers what can be pressed, such as buttons, tabs, menu items, options and boxes to tick. Links are not meant to be
 *        among them: what they lead to is a screen of its own
 * @param folds the folds that are opened on the way, such as {@code main details, [role=dialog] details}
 * @param navigation what stands on every page alike
 * @param content the content of a page beside its frame
 * @param rows a row of a list
 * @param lists a list
 * @param rowState the attribute of a row, or of something in it, that tells its state: rows in different states are pressed
 *        each on their own, as their menus differ
 * @param neverPressed the names of what is not pressed, looked for anywhere in the name, unless it is a tab or says that it
 *        opens a popup: such as signing out, and what destroys or sends
 * @param forgottenCookies the cookies that are taken away before a screen is opened
 * @param themeAttribute the attribute of the root element that names the theme shown
 * @param signInPath the path of the sign-in page: a signed-in screen that ends there has lost its session
 * @param listedPath whether the screens of the walk show a path: a press that leads to a path that is not shown is a finding
 * @param navigationScreen the name of the screen on which what the navigation opens is pressed, so that the other screens of the
 *        same session press only what their navigation has besides; null when every screen presses all of its navigation
 * @param quietFrames the number of frames in which an opened part has to add and take away no node without input
 * @param hidden what is only told to a screen reader, which is not pressed, such as {@code .sr-only}
 */
public record WalkRules(String popups, String openers, String folds, String navigation, String content, String rows,
        String lists, String rowState, Pattern neverPressed, List<String> forgottenCookies, String themeAttribute,
        String signInPath, Predicate<String> listedPath, @Nullable String navigationScreen, int quietFrames,
        String hidden) {

    /**
     * Validates.
     *
     * @throws NullPointerException when a component other than {@code navigationScreen} is null
     * @throws IllegalArgumentException when a text is blank or {@code quietFrames} is not positive
     */
    public WalkRules {
        requireText(popups, "popups");
        requireText(openers, "openers");
        requireText(folds, "folds");
        requireText(navigation, "navigation");
        requireText(content, "content");
        requireText(rows, "rows");
        requireText(lists, "lists");
        requireText(rowState, "rowState");
        Objects.requireNonNull(neverPressed, "neverPressed");
        forgottenCookies = List.copyOf(forgottenCookies);
        requireText(themeAttribute, "themeAttribute");
        requireText(signInPath, "signInPath");
        requireText(hidden, "hidden");
        Objects.requireNonNull(listedPath, "listedPath");
        if (quietFrames < 1) {
            throw new IllegalArgumentException("quietFrames is not positive: " + quietFrames);
        }
    }

    /**
     * These rules without a navigation screen, so that every screen presses all of its navigation: for a walk of some of the
     * screens, among which the navigation screen may not be.
     *
     * @return the changed copy
     */
    public WalkRules withoutNavigationScreen() {
        return new WalkRules(popups, openers, folds, navigation, content, rows, lists, rowState, neverPressed, forgottenCookies,
                themeAttribute, signInPath, listedPath, null, quietFrames, hidden);
    }

    /** The rules as the scripts read them. */
    Map<String, Object> scriptArguments() {
        return Map.ofEntries(Map.entry("popups", popups), Map.entry("openers", openers), Map.entry("folds", folds),
                Map.entry("navigation", navigation), Map.entry("content", content), Map.entry("rows", rows),
                Map.entry("lists", lists), Map.entry("rowState", rowState), Map.entry("themeAttribute", themeAttribute),
                Map.entry("quietFrames", quietFrames), Map.entry("hidden", hidden));
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException("The " + name + " is blank.");
        }
    }
}
