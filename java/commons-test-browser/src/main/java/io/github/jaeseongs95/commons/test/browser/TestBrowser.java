// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.jspecify.annotations.Nullable;

/**
 * The one {@link DevToolsBrowser} of a test class: started before the first test, closed after the last. Each page opened with {@link DevToolsBrowser#page} has cookies, storage and a
 * cache of its own in it. Register it with {@code @RegisterExtension}, on a static field, or on an instance field of a class with one instance for all its tests.
 *
 * <p>The folder of the browser is a temporary folder of JUnit, which the test class declares and passes in, so that JUnit makes and deletes it; the browser removes its own profile
 * in it when it ends.
 *
 * <pre>{@code
 * @TempDir
 * static Path work;
 *
 * @RegisterExtension
 * static final TestBrowser BROWSER = TestBrowser.ofPages(browser, pages, () -> work, 1440, 900);
 * }</pre>
 */
public final class TestBrowser implements BeforeAllCallback, AfterAllCallback {

    private final BrowserSettings settings;
    private final PageSettings pages;
    private final Supplier<Path> temporary;
    private final int width;
    private final int height;
    private final boolean skipWithoutBrowser;
    private @Nullable Path folder;
    private @Nullable DevToolsBrowser browser;

    private TestBrowser(BrowserSettings settings, PageSettings pages, Supplier<Path> temporary, int width, int height, boolean skipWithoutBrowser) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.pages = Objects.requireNonNull(pages, "pages");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
        this.width = width;
        this.height = height;
        this.skipWithoutBrowser = skipWithoutBrowser;
    }

    /**
     * A browser for the pages of a server that runs. The class fails when the machine has no browser.
     *
     * @param settings how the browser is found and waited for
     * @param pages what the pages are told
     * @param temporary gives the temporary folder of JUnit for the browser; asked before the first test
     * @param width the width of the first page
     * @param height the height of the first page
     * @return the extension
     */
    public static TestBrowser ofPages(BrowserSettings settings, PageSettings pages, Supplier<Path> temporary, int width, int height) {
        return new TestBrowser(settings, pages, temporary, width, height, false);
    }

    /**
     * As {@link #ofPages}, but the class is skipped, not failed, when the machine has no browser.
     *
     * @param settings how the browser is found and waited for
     * @param pages what the pages are told
     * @param temporary gives the temporary folder of JUnit for the browser; asked before the first test
     * @param width the width of the first page
     * @param height the height of the first page
     * @return the extension
     */
    public static TestBrowser ofPagesOrSkip(BrowserSettings settings, PageSettings pages, Supplier<Path> temporary, int width, int height) {
        return new TestBrowser(settings, pages, temporary, width, height, true);
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        if (skipWithoutBrowser) {
            HeadlessBrowser.executableOrSkip(settings.executables());
        }
        Path made = Objects.requireNonNull(temporary.get(), "the temporary folder of the browser is not there yet");
        folder = made;
        browser = DevToolsBrowser.start(settings, pages, made, width, height);
    }

    @Override
    public void afterAll(ExtensionContext context) throws Exception {
        if (browser != null) {
            browser.close();
        }
    }

    /**
     * The first page of the browser.
     *
     * @return the page
     * @throws NullPointerException before the first test or when the browser did not start
     */
    public DevToolsBrowser get() {
        return Objects.requireNonNull(browser, "the browser runs from before the first test to after the last");
    }

    /**
     * The temporary folder of the browser, for a further browser of the same class in a folder beneath it.
     *
     * @return the folder
     * @throws NullPointerException before the first test
     */
    public Path folder() {
        return Objects.requireNonNull(folder, "the folder is there from before the first test on");
    }
}
