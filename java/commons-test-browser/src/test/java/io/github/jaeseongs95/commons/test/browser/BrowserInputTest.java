// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("browser")
class BrowserInputTest {

    private static final String PAGE = """
            <!DOCTYPE html><html lang="en"><head><title>Form</title>
            <meta name="viewport" content="width=device-width, initial-scale=1"></head><body>
            <form onsubmit="event.preventDefault(); document.getElementById('sent').textContent = document.getElementById('name').value">
            <label for="name">Name</label> <input id="name"> <button>Send</button></form>
            <p id="sent"></p>
            <script>window.inline = true;</script>
            </body></html>""";

    // TODO-CASE A page is typed into, tapped and walked with the keys as a person does it, on an emulated device.
    @Test
    void aPersonFillsAFormOnAnEmulatedDevice(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> Browsers.answer(exchange, "text/html; charset=utf-8", PAGE));
        server.start();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open(Browsers.base(server) + "/", 384, 832, DevToolsBrowser.Device.PHONE);
            assertThat(browser.evaluate("window.innerWidth").asInt()).isEqualTo(384);
            assertThat(browser.evaluate("matchMedia('(pointer: coarse)').matches").asBoolean()).isTrue();
            assertThat(browser.evaluate("navigator.userAgent").asString()).contains("Mobile");
            browser.setViewport(1440, 900, DevToolsBrowser.Device.DESKTOP);
            assertThat(browser.evaluate("matchMedia('(pointer: coarse)').matches").asBoolean()).isFalse();

            browser.focus("textbox", "Name"::equals);
            browser.type("first");
            browser.press(DevToolsBrowser.Key.ENTER);
            browser.until("document.getElementById('sent').textContent === 'first'");

            browser.evaluate("document.getElementById('name').value = 'second'");
            browser.tabTo("button", "Send"::equals);
            browser.press(DevToolsBrowser.Key.SPACE);
            browser.until("document.getElementById('sent').textContent === 'second'");

            browser.evaluate("document.getElementById('name').value = 'third'");
            browser.tap("button", "Send"::equals);
            browser.until("document.getElementById('sent').textContent === 'third'");
            assertThat(browser.names("button")).containsExactly("Send");
            assertThat(browser.consoleErrors()).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    // TODO-CASE A blocked script is reported as a violation of the content security policy until the observed errors are cleared.
    @Test
    void aBlockedScriptIsReportedUntilCleared(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Security-Policy", "script-src 'none'");
            Browsers.answer(exchange, "text/html; charset=utf-8", PAGE);
        });
        server.start();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open(Browsers.base(server) + "/");
            assertThat(browser.cspViolations()).anyMatch(violation -> violation.startsWith("dom: script-src"));
            assertThat(browser.evaluate("Array.isArray(window.testViolations)").asBoolean()).isTrue();

            browser.clearObservedErrors();
            assertThat(browser.cspViolations()).isEmpty();
        } finally {
            server.stop(0);
        }
    }
}
