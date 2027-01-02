// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpServer;
import io.github.jaeseongs95.commons.test.browser.Browsers;
import org.jspecify.annotations.Nullable;

/** The planted pages of a test on a server of its own, and the settings that they are written to. */
final class Site implements AutoCloseable {

    static final CheckSettings SETTINGS = new CheckSettings(".sr-only", ".line-clamp-1", "th[data-column]", "data-column",
            "[data-head]", "button[data-columns]", "main", "[role=dialog], [role=alertdialog], [role=menu]", "nav", "[data-guard]",
            "data-theme", 160, 2, 32);

    private static final String HEAD = """
            <!DOCTYPE html><html lang="en"><head><title>Page</title><link rel="icon" href="data:,">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>body { margin: 8px; font: 16px sans-serif; background: #fff; color: #000 }
            button { min-width: 48px; min-height: 48px; cursor: pointer }</style></head><body>""";

    private final HttpServer server;
    /** The requests that were no read. */
    final AtomicInteger writes = new AtomicInteger();

    Site() throws IOException {
        server = Browsers.server();
        server.createContext("/", exchange -> {
            if (!"GET".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            Browsers.answer(exchange, "text/html; charset=utf-8", HEAD);
        });
        server.start();
    }

    /** Serves the body of a page at the path. */
    Site page(String path, String body) {
        return page(path, () -> body);
    }

    Site page(String path, Supplier<String> body) {
        server.createContext(path, exchange -> {
            if (!"GET".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            Browsers.answer(exchange, "text/html; charset=utf-8", HEAD + body.get() + "</body></html>");
        });
        return this;
    }

    String url(String path) {
        return Browsers.base(server) + path;
    }

    /** The rules of the walks of the tests. */
    static WalkRules rules(Map<String, Boolean> listedPaths, @Nullable String navigationScreen) {
        return new WalkRules("[role=dialog], [role=alertdialog], [role=menu]",
                "button, [role=tab], [role=menuitem]:not(a), [role=menuitemcheckbox], [role=menuitemradio], [role=option], "
                        + "input[type=checkbox], input[type=radio]",
                "main details, [role=dialog] details", "nav, aside", "main", "tbody tr, ul[aria-label] > li", "table, ul",
                "data-state", Pattern.compile("\\b(sign out|log ?out|delete)\\b", Pattern.CASE_INSENSITIVE), java.util.List.of("rows"),
                "data-theme", "/login", listedPaths::containsKey, navigationScreen, 2, ".sr-only");
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
