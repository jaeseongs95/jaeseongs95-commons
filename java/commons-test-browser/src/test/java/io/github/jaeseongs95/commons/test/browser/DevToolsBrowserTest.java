// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.JsonNode;

/** What the browser of the script tests tells about a page that does not load or a connection that ends. */
@Tag("browser")
@VeridgerKind("INT")
class DevToolsBrowserTest {

    private static final byte[] PAGE = "<!DOCTYPE html><html lang=\"en\"><head><title>Page</title></head><body><p>text</p></body></html>"
            .getBytes(StandardCharsets.UTF_8);

    @Test
    @VeridgerCase("CF-TC-INT-0045")
    @DisplayName("a page that is refused, fails or breaks off is told with its reason, not as a browser without an answer; an "
            + "opened address the server does not know shows its page")
    void aPageThatDoesNotLoadIsToldWithItsReason(@TempDir Path work) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ok", exchange -> answer(exchange, 200, PAGE.length));
        server.createContext("/missing", exchange -> answer(exchange, 404, PAGE.length));
        server.createContext("/fault", exchange -> answer(exchange, 500, PAGE.length));
        server.createContext("/broken", exchange -> answer(exchange, 200, PAGE.length + 1000));
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open(base + "/ok");
            assertThatIllegalStateException().isThrownBy(() -> browser.submit("location.assign(\"/fault\")"))
                    .withMessage("the page did not load: HTTP 500 for " + base + "/fault");
            browser.open(base + "/ok");
            assertThatIllegalStateException().isThrownBy(() -> browser.submit("location.assign(\"/missing\")"))
                    .withMessage("the page did not load: HTTP 404 for " + base + "/missing");
            browser.open(base + "/ok");
            assertThatIllegalStateException().isThrownBy(() -> browser.submit("location.assign(\"/broken\")"))
                    .withMessageStartingWith("the page did not load: net::ERR_").withMessageEndingWith(base + "/broken");
            assertThatIllegalStateException().isThrownBy(() -> browser.open(base + "/fault"))
                    .withMessageContaining("HTTP 500");

            browser.open(base + "/missing");
            assertThat(browser.evaluate("document.title").asString()).isEqualTo("Page");
            browser.submit("location.assign(\"/ok\")");
            assertThat(browser.evaluate("location.pathname").asString()).isEqualTo("/ok");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0046")
    @DisplayName("a call that waits for a page fails at once, with the reason, when the browser closes the connection to it, not "
            + "as a browser without an answer after the limit of a call")
    void aCallFailsAtOnceWhenTheConnectionCloses(@TempDir Path work) throws Exception {
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            DevToolsBrowser page = browser.page(800, 600);
            FutureTask<JsonNode> waiting = new FutureTask<>(
                    () -> page.evaluate("window.asked = true, new Promise(() => {})"));
            Thread.ofVirtual().start(waiting);
            page.until("window.asked === true");

            page.close();

            assertThatThrownBy(waiting::get).cause().isInstanceOf(IllegalStateException.class)
                    .hasMessage("the browser closed the connection");
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0047")
    @DisplayName("waiting for something a page does not draw tells the uncaught exception of its script and the script that did "
            + "not load")
    void aWaitThatFailsTellsWhatWentWrongInThePage(@TempDir Path work) throws Exception {
        byte[] broken = ("<!DOCTYPE html><html lang=\"en\"><head><title>Page</title></head><body>"
                + "<script src=\"/gone.js\"></script><script>throw new Error(\"the app broke\")</script></body></html>")
                .getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                boolean page = "/".equals(exchange.getRequestURI().getPath());
                exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
                exchange.sendResponseHeaders(page ? 200 : 404, page ? broken.length : -1);
                if (page) {
                    exchange.getResponseBody().write(broken);
                }
            }
        });
        server.start();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            // what is asked for never comes, so a short bound tells the same as a long one
            assertThatIllegalStateException().isThrownBy(() -> browser.until("document.getElementById('app')", Duration.ofMillis(100)))
                    .withMessageContaining("did not come").withMessageContaining("the app broke").withMessageContaining("404");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0048")
    @DisplayName("a document that is left for an opened address asks the server for nothing more, and the opened one asks as it likes")
    void aDocumentThatIsLeftAsksForNothingMore(@TempDir Path work) throws Exception {
        List<String> asked = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            asked.add(exchange.getRequestURI().getPath());
            answer(exchange, "text/html; charset=utf-8", """
                    <!DOCTYPE html><html lang="en"><head><title>Page</title></head><body><script>
                    const ask = (when) => {
                      const request = new XMLHttpRequest();
                      request.open("GET", when + "-request");
                      request.send();
                      return fetch(when + "-fetch");
                    };
                    addEventListener("beforeunload", () => ask("/left"));
                    window.ask = ask;
                    </script></body></html>""");
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open(base + "/first");
            browser.open(base + "/second");
            browser.evaluate("ask(\"/opened\").then(() => true)");
            browser.settleRequests();

            assertThat(asked).contains("/first", "/second", "/opened-request", "/opened-fetch")
                    .doesNotContain("/left-request", "/left-fetch");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0049")
    @DisplayName("a worker, which the emulation of a page does not reach, has the same browser name as a page of a desktop")
    void aWorkerHasTheNameOfTheEmulatedDesktop(@TempDir Path work) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> answer(exchange, 200, PAGE.length));
        server.createContext("/worker.js", exchange -> answer(exchange, "text/javascript",
                "onconnect = (event) => event.ports[0].postMessage(navigator.userAgent);"));
        server.start();
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            browser.open("http://127.0.0.1:" + server.getAddress().getPort() + "/", 1280, 800, DevToolsBrowser.Device.DESKTOP);

            String worker = browser.evaluate("new Promise((done) => { new SharedWorker(\"/worker.js\").port.onmessage = "
                    + "(event) => done(event.data); })").asString();

            assertThat(worker).isEqualTo(browser.evaluate("navigator.userAgent").asString());
        } finally {
            server.stop(0);
        }
    }

    // TODO-CASE A page with a virtual authenticator makes a passkey as a built-in one does, after it went to the address too,
    // has one authenticator at a time, and can be given a new one after that is taken away.
    @Test
    void aVirtualAuthenticatorMakesAPasskey(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/", exchange -> answer(exchange, 200, PAGE.length));
        server.start();
        // a browser makes no passkey for an IP address
        String address = "http://localhost:" + server.getAddress().getPort() + "/";
        String create = """
                navigator.credentials.create({ publicKey: {
                    challenge: new Uint8Array(32), rp: { name: "Test" },
                    user: { id: new Uint8Array(16), name: "owner", displayName: "Owner" },
                    pubKeyCredParams: [{ type: "public-key", alg: -7 }],
                    authenticatorSelection: { residentKey: "required", userVerification: "required" }
                } }).then((made) => made.type + " " + made.authenticatorAttachment)""";
        try (DevToolsBrowser browser = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            DevToolsBrowser page = browser.page(800, 600);
            String first = page.addVirtualAuthenticator();
            page.open(address);

            assertThat(page.evaluate(create).asString()).isEqualTo("public-key platform");
            assertThatIllegalStateException().isThrownBy(page::addVirtualAuthenticator)
                    .withMessageContaining("WebAuthn.addVirtualAuthenticator failed");

            page.removeVirtualAuthenticator(first);
            assertThatIllegalStateException().isThrownBy(() -> page.removeVirtualAuthenticator(first))
                    .withMessageContaining("WebAuthn.removeVirtualAuthenticator failed");
            assertThat(page.addVirtualAuthenticator()).isNotEqualTo(first);
            assertThat(page.evaluate(create).asString()).isEqualTo("public-key platform");
        } finally {
            server.stop(0);
        }
    }

    // TODO-CASE Clearing the cookies of a page takes all of them, also those scripts cannot read, and leaves those of the pages
    // of other contexts, the first page of the browser among them.
    @Test
    void clearingTheCookiesLeavesThoseOfOtherPages(@TempDir Path work) throws Exception {
        HttpServer server = Browsers.server();
        server.createContext("/set", exchange -> {
            exchange.getResponseHeaders().add("Set-Cookie", "hidden=yes; Path=/; HttpOnly");
            answer(exchange, 200, PAGE.length);
        });
        server.createContext("/sent", exchange -> answer(exchange, "text/plain; charset=utf-8",
                "cookies: " + exchange.getRequestHeaders().getOrDefault("Cookie", List.of())));
        server.start();
        String base = Browsers.base(server);
        try (DevToolsBrowser first = DevToolsBrowser.start(Browsers.SETTINGS, Browsers.PAGES, work, 1280, 800)) {
            DevToolsBrowser other = first.page(800, 600);
            setCookies(first, base);
            setCookies(other, base);

            other.clearCookies();

            assertThat(cookiesSent(other, base)).isEqualTo("cookies: []");
            assertThat(cookiesSent(first, base)).contains("hidden=yes", "read=yes");

            setCookies(other, base);
            first.clearCookies();

            assertThat(cookiesSent(first, base)).isEqualTo("cookies: []");
            assertThat(cookiesSent(other, base)).contains("hidden=yes", "read=yes");
        } finally {
            server.stop(0);
        }
    }

    private static void setCookies(DevToolsBrowser page, String base) {
        page.open(base + "/set");
        page.evaluate("document.cookie = \"read=yes; Path=/\"");
    }

    private static String cookiesSent(DevToolsBrowser page, String base) {
        page.open(base + "/sent");
        return page.evaluate("document.body.innerText").asString();
    }

    private static void answer(HttpExchange exchange, String type, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    /** Answers with the page and the length {@code announced}; a greater length than the page has breaks the answer off. */
    private static void answer(HttpExchange exchange, int status, int announced) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(status, announced);
            exchange.getResponseBody().write(PAGE);
            exchange.getResponseBody().flush();
        }
    }
}
