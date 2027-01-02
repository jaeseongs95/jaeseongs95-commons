// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.List;
import java.util.Objects;

/**
 * Something that is wrong on a screen.
 *
 * @param screen the name of the screen
 * @param window the window in which it was seen
 * @param trail the keys of what was pressed to get there, empty for the screen as it opens
 * @param check what kind of thing is wrong
 * @param detail what is wrong, in full
 */
public record Finding(String screen, Window window, List<String> trail, String check, String detail) {

    /** Validates and copies the trail. */
    public Finding {
        Objects.requireNonNull(screen, "screen");
        Objects.requireNonNull(window, "window");
        trail = List.copyOf(trail);
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(detail, "detail");
    }
}
