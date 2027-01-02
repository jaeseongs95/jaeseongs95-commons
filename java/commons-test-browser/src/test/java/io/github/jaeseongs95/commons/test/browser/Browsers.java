// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** What the tests of this module that drive a real browser share: where a machine has its browsers, and a server of static pages. */
public final class Browsers {

    public static final Duration STUCK = Duration.ofMinutes(5);
    private static final Duration LIFETIME = Duration.ofHours(2);
    private static final Duration END_WAIT = Duration.ofSeconds(30);

    static final List<String> CHROMIUM = List.of(
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
            "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
            "/usr/bin/google-chrome",
            "/usr/bin/google-chrome-stable",
            "/usr/bin/chromium",
            "/usr/bin/chromium-browser",
            "/snap/bin/chromium",
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");

    public static final BrowserSettings SETTINGS = new BrowserSettings(CHROMIUM, STUCK, LIFETIME, END_WAIT);
    static final BrowserSettings FIREFOX = new BrowserSettings(
            List.of("C:\\Program Files\\Mozilla Firefox\\firefox.exe", "/usr/bin/firefox"), STUCK, LIFETIME, END_WAIT);
    public static final PageSettings PAGES = new PageSettings("en-US", "en-US,en;q=0.9", "UTC", "testViolations");

    private Browsers() {
    }

    /** A server on the loopback address; the caller adds its contexts, starts it and stops it. */
    public static HttpServer server() throws IOException {
        return HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    }

    public static String base(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public static void answer(HttpExchange exchange, String type, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
