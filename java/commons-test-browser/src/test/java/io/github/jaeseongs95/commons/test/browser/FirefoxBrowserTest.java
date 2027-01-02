// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@Tag("browser")
@VeridgerKind("INT")
class FirefoxBrowserTest {

    @Test
    @VeridgerCase("CF-TC-INT-0050")
    void firefoxOpensAPageAndLeavesNoProfile(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> Browsers.answer(exchange, "text/html; charset=utf-8",
                "<!DOCTYPE html><html lang=\"en\"><head><title>Page</title></head><body><p>text</p></body></html>"));
        server.start();
        try {
            try (FirefoxBrowser firefox = FirefoxBrowser.start(Browsers.FIREFOX, work)) {
                firefox.viewport(390, 844);
                firefox.open(Browsers.base(server) + "/");
                firefox.until("document.querySelector('p')");

                assertThat(firefox.evaluate("document.title")).isEqualTo("Page");
                assertThat(firefox.evaluate("window.innerWidth")).isEqualTo("390");
            }
            assertThat(work.resolve("profile")).doesNotExist();
        } finally {
            server.stop(0);
        }
    }
}
