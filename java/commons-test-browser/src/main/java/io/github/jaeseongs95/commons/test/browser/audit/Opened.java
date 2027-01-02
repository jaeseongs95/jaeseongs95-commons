// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.List;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;

/**
 * What the walk shows now and asks to have looked at: a screen as it opens, or a part of it that was opened. What looking
 * changes of the window, the theme, the focus and the scroll, the walk puts back.
 *
 * @param browser the page
 * @param window the window it is shown in
 * @param screen the name of the screen
 * @param trail the keys of what was pressed to get there, empty for the screen as it opens
 */
public record Opened(DevToolsBrowser browser, Window window, String screen, List<String> trail) {

    /** Copies the trail. */
    public Opened {
        trail = List.copyOf(trail);
    }

    /**
     * A finding about what is shown.
     *
     * @param check what kind of thing is wrong
     * @param detail what is wrong
     * @return the finding
     */
    public Finding finding(String check, String detail) {
        return new Finding(screen, window, trail, check, detail);
    }

    /**
     * A finding for each of what a check of {@link PageChecks} answered.
     *
     * @param check what kind of thing is wrong
     * @param details what is wrong
     * @return the findings
     */
    public List<Finding> findings(String check, List<String> details) {
        return details.stream().map(detail -> finding(check, detail)).toList();
    }
}
