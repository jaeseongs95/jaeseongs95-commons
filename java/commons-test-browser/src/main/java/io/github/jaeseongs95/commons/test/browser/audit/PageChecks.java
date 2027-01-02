// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import tools.jackson.databind.JsonNode;

/**
 * Looks at what a page of a {@link DevToolsBrowser} shows now, in the window as it is. Every check answers with what it found,
 * one text for each finding, in full; an empty list means that it found nothing.
 */
public final class PageChecks {

    private final CheckSettings settings;

    /**
     * Checks pages that are written as the settings say.
     *
     * @param settings how the pages are written and what they are held to
     */
    public PageChecks(CheckSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * What does not fit the window: a page that scrolls sideways, a list wider than its box, cut texts, words broken in the
     * middle, headings beside their values, rows that are too high, small targets, fields with small text, cut placeholders,
     * times on too many lines and a pointer that does not tell what can be pressed.
     *
     * @param browser the page
     * @param leastTarget the least width and height of a link or control
     * @param leastFieldText the least size of the text of a field
     * @return the findings
     */
    public List<String> layout(DevToolsBrowser browser, int leastTarget, int leastFieldText) {
        return texts(browser, Map.of("leastTarget", leastTarget, "leastFieldText", leastFieldText), "cut-text", "small-targets",
                "words-and-columns", "sideways", "layout");
    }

    /**
     * The words broken in the middle, the headings that do not stand over their values, the rows that are too high and the
     * buttons of forms that are folded away.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> wordsAndColumns(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "words-and-columns");
    }

    /**
     * The texts that a person cannot read to their end.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> cutText(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "cut-text", "shown-cut-text");
    }

    /**
     * The links and controls that are narrower or lower than {@code least}.
     *
     * @param browser the page
     * @param least the least width and height in pixels
     * @return the findings
     */
    public List<String> smallTargets(DevToolsBrowser browser, int least) {
        return texts(browser, Map.of("least", least), "small-targets", "page-small-targets");
    }

    /**
     * The texts and controls of the topmost popup, or of the page, that something else lies over. The page is scrolled to its
     * start afterwards.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> overlap(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "overlap");
    }

    /**
     * With the text of the browser larger than usual ({@link DevToolsBrowser#textSize}): what scrolls sideways or is cut, and a
     * list that scrolls without the button of its columns in sight.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> largeText(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "cut-text", "sideways", "large-text");
    }

    /**
     * Whether the element that the selector finds first is inside of the window, with no text in it cut.
     *
     * @param browser the page
     * @param selector the selector of the element, which has to be there
     * @return the findings
     */
    public List<String> insideWindow(DevToolsBrowser browser, String selector) {
        return texts(browser, Map.of("selector", selector), "cut-text", "inside-window");
    }

    /**
     * Whether a current link of a navigation looks different from the link beside it and has a ring when it has the focus; in
     * forced colors, by more than its colors. The link gets the focus.
     *
     * @param browser the page
     * @param index the place of the link among the shown current links of all navigations, from zero
     * @return the findings
     */
    public List<String> currentItemWithoutColor(DevToolsBrowser browser, int index) {
        return texts(browser, Map.of("index", index), "current-item");
    }

    /**
     * The words and controls of the tables that reach past the right edge of their cell.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> outOfCells(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "out-of-cells");
    }

    /**
     * Goes round the page with the Tab key: each thing that takes the focus is in the window and no bar hides it, and the key
     * leads out of the page again, so that nothing holds it.
     *
     * @param browser the page, freshly opened
     * @return the findings
     */
    public List<String> tabOrder(DevToolsBrowser browser) {
        List<String> problems = new ArrayList<>();
        browser.evaluate("delete window.__tabbed, true");
        // the key visits an element of the page once before it leaves the page, so no walk is longer than the page has elements
        for (int left = browser.evaluate("document.querySelectorAll('*').length").asInt(); left > 0; left--) {
            browser.press(DevToolsBrowser.Key.TAB);
            JsonNode step = Scripts.run(browser, Map.of(), "bar-at", "tab-step");
            step.path("hidden").forEach(hidden -> problems.add("the focus is out of sight: " + hidden.asString()));
            if (step.path("end").asBoolean()) {
                if (step.path("reached").asInt() == 0) {
                    problems.add("nothing takes the Tab key");
                }
                if (step.has("trapped")) {
                    problems.add("the Tab key goes back before it left the page, at " + step.path("trapped").asString());
                }
                return List.copyOf(problems);
            }
        }
        problems.add("the Tab key never comes round");
        return List.copyOf(problems);
    }

    /**
     * Gives the focus to each control of the content, forwards and back, and tells those that a fixed or sticky bar hides then,
     * and that no control takes the focus.
     *
     * @param browser the page
     * @return the findings
     */
    public List<String> focusInSight(DevToolsBrowser browser) {
        return texts(browser, Map.of(), "bar-at", "focus-in-sight");
    }

    /**
     * Shows the page in a theme, through the theme attribute of its root element, and waits until it stands still.
     *
     * @param browser the page
     * @param theme the name of the theme
     */
    public void theme(DevToolsBrowser browser, String theme) {
        browser.evaluate("document.documentElement.setAttribute(" + Scripts.quoted(settings.themeAttribute()) + ", "
                + Scripts.quoted(theme) + ")");
        Scripts.run(browser, Map.of(), "still");
    }

    /**
     * The texts, links among words, and fields that do not stand out enough from their ground in a theme, which is left shown.
     *
     * @param browser the page
     * @param theme the name of the theme
     * @return the findings
     */
    public List<String> contrast(DevToolsBrowser browser, String theme) {
        theme(browser, theme);
        return texts(browser, Map.of("theme", theme), "contrast");
    }

    /**
     * What breaks a rule of WCAG 2.2 up to level AA in a theme, which is left shown, as axe-core finds it. The source of axe is
     * run by the DevTools protocol, so the content security policy of the page stays as it is.
     *
     * @param browser the page
     * @param axeSource the text of {@code axe.min.js}
     * @param theme the name of the theme
     * @return the findings, each with the selector, the name and the whole markup of the element
     */
    public List<String> axe(DevToolsBrowser browser, String axeSource, String theme) {
        return axe(browser, axeSource, theme, false);
    }

    /**
     * What breaks the one rule of {@link #axe} that a theme decides, the contrast of the colors. A page that is looked at in
     * several themes needs all the rules in one of them and only this one in the others: a theme changes no name, role or size.
     *
     * @param browser the page
     * @param axeSource the text of {@code axe.min.js}
     * @param theme the name of the theme, which is left shown
     * @return the findings, as those of {@link #axe}
     */
    public List<String> axeColors(DevToolsBrowser browser, String axeSource, String theme) {
        return axe(browser, axeSource, theme, true);
    }

    private List<String> axe(DevToolsBrowser browser, String axeSource, String theme, boolean colorsOnly) {
        if (!browser.evaluate("Boolean(window.axe)").asBoolean()) {
            browser.evaluate(axeSource + "\n;true");
        }
        theme(browser, theme);
        return texts(browser, Map.of("theme", theme, "colorsOnly", colorsOnly), "axe-violations");
    }

    private List<String> texts(DevToolsBrowser browser, Map<String, ?> args, String... files) {
        return Scripts.texts(Scripts.run(browser, arguments(args), files));
    }

    private Map<String, Object> arguments(Map<String, ?> args) {
        Map<String, Object> all = new HashMap<>(args);
        all.put("settings", settings.scriptArguments());
        return all;
    }
}
