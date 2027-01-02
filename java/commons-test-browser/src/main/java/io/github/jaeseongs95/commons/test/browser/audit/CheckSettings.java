// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.Map;
import java.util.Objects;

/**
 * How the pages that {@link PageChecks} looks at are written, and the numbers that they are held to. There are no defaults: the
 * consuming project states them once.
 *
 * @param hidden the selector of what is only told to a screen reader, such as {@code .sr-only}
 * @param shortened the selector of the names that are cut to one line on purpose, such as {@code .line-clamp-1}
 * @param column the selector of the heading cell of a column of a list, such as {@code th[data-column]}
 * @param columnName the attribute of such a cell that names the column
 * @param columnHead the selector, inside of such a cell, of the words of the heading
 * @param columnsButton the selector, beside a table, of the button that sets its columns
 * @param content the selector of the content of a page beside its frame, such as {@code main}
 * @param popups the selector of what lies over a page on purpose
 * @param navigation the selector of a navigation
 * @param focusGuards the selector of the hidden elements around a popup that hand the focus on the moment they get it. The rule of
 *        axe about hidden elements that take the focus does not hold for them
 * @param themeAttribute the attribute of the root element that names the theme shown
 * @param longestRow the height in pixels above which a row of a list with no part opened is too high
 * @param mostTimeLines the number of lines that a time may take
 * @param largeTextPixels the size of the root text from which on the text counts as large, and a table may scroll under its
 *        fixed column
 */
public record CheckSettings(String hidden, String shortened, String column, String columnName, String columnHead,
        String columnsButton, String content, String popups, String navigation, String focusGuards, String themeAttribute,
        int longestRow, int mostTimeLines, int largeTextPixels) {

    /**
     * Validates.
     *
     * @throws NullPointerException when a component is null
     * @throws IllegalArgumentException when a text is blank or a number is not positive
     */
    public CheckSettings {
        requireText(hidden, "hidden");
        requireText(shortened, "shortened");
        requireText(column, "column");
        requireText(columnName, "columnName");
        requireText(columnHead, "columnHead");
        requireText(columnsButton, "columnsButton");
        requireText(content, "content");
        requireText(popups, "popups");
        requireText(navigation, "navigation");
        requireText(focusGuards, "focusGuards");
        requireText(themeAttribute, "themeAttribute");
        if (longestRow < 1 || mostTimeLines < 1 || largeTextPixels < 1) {
            throw new IllegalArgumentException("a number of the checks is not positive");
        }
    }

    Map<String, Object> scriptArguments() {
        return Map.ofEntries(Map.entry("hidden", hidden), Map.entry("shortened", shortened), Map.entry("column", column),
                Map.entry("columnName", columnName), Map.entry("columnHead", columnHead), Map.entry("columnsButton", columnsButton),
                Map.entry("content", content), Map.entry("popups", popups), Map.entry("navigation", navigation),
                Map.entry("focusGuards", focusGuards),
                Map.entry("longestRow", longestRow), Map.entry("mostTimeLines", mostTimeLines),
                Map.entry("largeTextPixels", largeTextPixels));
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException("The " + name + " is blank.");
        }
    }
}
