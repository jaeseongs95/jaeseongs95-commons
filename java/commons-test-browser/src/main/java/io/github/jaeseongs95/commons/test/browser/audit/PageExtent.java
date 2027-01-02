// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.ArrayList;
import java.util.List;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import tools.jackson.databind.JsonNode;

/** How far a page reaches: a screen of many records stays as wide as its window and within a few windows of it. */
public final class PageExtent {

    private PageExtent() {
    }

    /**
     * What is wrong with the extent of the page: wider than its window, or as long as the given number of windows or longer.
     *
     * @param browser the page
     * @param width the width of its window
     * @param windows the number of window heights that the page has to stay below
     * @return the findings, empty when the page is within its bounds
     */
    public static List<String> problems(DevToolsBrowser browser, int width, double windows) {
        JsonNode page = browser.evaluate("({ width: document.documentElement.scrollWidth, "
                + "windows: document.documentElement.scrollHeight / innerHeight })");
        List<String> problems = new ArrayList<>();
        if (page.path("width").asInt() > width) {
            problems.add("scrolls sideways: " + page.path("width").asInt() + "px in a window of " + width + "px");
        }
        if (page.path("windows").asDouble() >= windows) {
            problems.add("is " + page.path("windows").asDouble() + " windows long, not less than " + windows);
        }
        return List.copyOf(problems);
    }

    /**
     * As {@link #problems}, but fails.
     *
     * @param browser the page
     * @param width the width of its window
     * @param windows the number of window heights that the page has to stay below
     * @throws AssertionError when the page is not within its bounds
     */
    public static void assertBounded(DevToolsBrowser browser, int width, double windows) {
        List<String> problems = problems(browser, width, windows);
        if (!problems.isEmpty()) {
            throw new AssertionError("the page " + browser.evaluate("location.href").asString() + " " + String.join("; ", problems));
        }
    }
}
