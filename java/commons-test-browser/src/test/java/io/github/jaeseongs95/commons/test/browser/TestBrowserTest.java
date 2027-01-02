// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@Tag("browser")
@VeridgerKind("INT")
class TestBrowserTest {

    @TempDir
    static Path work;

    @RegisterExtension
    static final TestBrowser BROWSER = TestBrowser.ofPages(Browsers.SETTINGS, Browsers.PAGES, () -> work, 1280, 800);

    @Test
    @VeridgerCase("CF-TC-INT-0061")
    void eachPageKeepsItsOwnStorage() throws Exception {
        HttpServer server = server();
        try (DevToolsBrowser first = BROWSER.get().page(800, 600); DevToolsBrowser second = BROWSER.get().page(800, 600)) {
            first.open(Browsers.base(server) + "/");
            second.open(Browsers.base(server) + "/");
            first.evaluate("localStorage.setItem('key', 'first')");

            assertThat(second.evaluate("localStorage.getItem('key')").isNull()).isTrue();
            assertThat(BROWSER.folder()).isEqualTo(work);
            assertThat(work.resolve("profile")).isDirectory();
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer server() throws IOException {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> Browsers.answer(exchange, "text/html; charset=utf-8",
                "<!DOCTYPE html><html lang=\"en\"><head><title>Page</title></head><body></body></html>"));
        server.start();
        return server;
    }
}
