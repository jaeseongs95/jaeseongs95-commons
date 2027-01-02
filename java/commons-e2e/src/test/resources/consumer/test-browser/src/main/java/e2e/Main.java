// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import io.github.jaeseongs95.commons.test.browser.BrowserSettings;
import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import io.github.jaeseongs95.commons.test.browser.PageSettings;
import io.github.jaeseongs95.commons.test.browser.TestBrowser;

/** No browser is started: the published module resolves with what it hands out in its API, and a caller of it compiles. */
public final class Main {
    public static void main(String[] args) {
        Duration limit = Duration.ofMinutes(1);
        BrowserSettings settings = new BrowserSettings(List.of("browser"), limit, limit, limit);
        PageSettings pages = new PageSettings("en-US", "en", "UTC", "violations");
        // A JUnit extension: making it starts nothing.
        TestBrowser browser = TestBrowser.ofPages(settings, pages, () -> Path.of("work"), 800, 600);
        System.out.println("e2e.browser.places=" + settings.executables().size());
        System.out.println("e2e.browser.extension=" + browser.getClass().getSimpleName());
    }

    /** Compiled, never called: the values of a page are JSON nodes, so the JSON library comes with the module. */
    static String title(Path work, BrowserSettings settings, PageSettings pages) throws Exception {
        try (DevToolsBrowser browser = DevToolsBrowser.start(settings, pages, work, 800, 600)) {
            return browser.evaluate("document.title").asString();
        }
    }
}
