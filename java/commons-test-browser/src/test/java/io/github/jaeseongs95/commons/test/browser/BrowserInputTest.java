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
class BrowserInputTest {

    private static final String PAGE = """
            <!DOCTYPE html><html lang="en"><head><title>Form</title>
            <meta name="viewport" content="width=device-width, initial-scale=1"></head><body>
            <form onsubmit="event.preventDefault(); document.getElementById('sent').textContent = document.getElementById('name').value">
            <label for="name">Name</label> <input id="name"> <button>Send</button></form>
            <p id="sent"></p>
            <script>window.inline = true;</script>
            </body></html>""";

    private static final String POINTER_PAGE = """
            <!DOCTYPE html><html lang="en"><head><title>Pointer</title></head><body>
            <div id="pad" style="position:fixed;left:0;top:0;width:300px;height:300px"></div>
            <script>window.sawEarly = window.early === true;
            window.seen = [];
            for (const kind of ['mousedown', 'mouseup']) {
              document.addEventListener(kind, event => window.seen.push(kind + ' ' + event.clientX + ' ' + event.clientY));
            }</script>
            </body></html>""";

    // TODO-CASE the pointer rests on a point and drags from one point to another, and a script for new documents runs before theirs
    @Test
    void aPersonPointsAndDrags(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> Browsers.answer(exchange, "text/html; charset=utf-8", POINTER_PAGE));
        server.start();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.onNewDocuments("window.early = true");
            browser.open(Browsers.base(server) + "/");
            assertThat(browser.evaluate("window.sawEarly").asBoolean()).isTrue();

            browser.hover(50, 60);
            assertThat(browser.evaluate("document.getElementById('pad').matches(':hover')").asBoolean()).isTrue();

            browser.drag(20, 30, 220, 130);
            assertThat(browser.evaluate("window.seen.join()").asString()).isEqualTo("mousedown 20 30,mouseup 220 130");
        } finally {
            server.stop(0);
        }
    }

    // TODO-CASE forced colors are drawn for the scheme that is asked for, and a network that is taken away comes back
    @Test
    void aPersonForcesColorsAndLosesTheNetwork(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> Browsers.answer(exchange, "text/html; charset=utf-8", PAGE));
        server.start();
        String reached = "fetch('/').then(() => true, () => false)";
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open(Browsers.base(server) + "/");
            browser.forceColors("dark");
            assertThat(browser.evaluate("matchMedia('(forced-colors: active)').matches").asBoolean()).isTrue();
            assertThat(browser.evaluate("matchMedia('(prefers-color-scheme: dark)').matches").asBoolean()).isTrue();
            browser.forceColors("light");
            assertThat(browser.evaluate("matchMedia('(prefers-color-scheme: light)').matches").asBoolean()).isTrue();

            browser.offline(true);
            assertThat(browser.evaluate(reached).asBoolean()).isFalse();
            browser.offline(false);
            assertThat(browser.evaluate(reached).asBoolean()).isTrue();
        } finally {
            server.stop(0);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0043")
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

    @Test
    @VeridgerCase("CF-TC-INT-0044")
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
