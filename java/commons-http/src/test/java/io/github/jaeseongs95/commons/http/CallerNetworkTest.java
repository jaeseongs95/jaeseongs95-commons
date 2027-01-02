// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.net.ssl.SSLHandshakeException;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.TlsStandIn;

/** The certificates and the proxy that a caller gives with the system properties of Java. */
@VeridgerKind("UNIT")
@Timeout(120)
class CallerNetworkTest {
    private static final Duration CONNECT = Duration.ofSeconds(15);

    private final HttpClient ofThisProcess = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @TempDir
    Path folder;

    @AfterEach
    void closeTheClientOfThisProcess() {
        ofThisProcess.close();
    }

    /** The client of a command whose caller has given these properties; the builder is set up for it as well. */
    private HttpClient clientDuring(Map<String, String> properties, HttpClient.Builder ofALibrary) {
        AtomicReference<HttpClient> client = new AtomicReference<>(ofThisProcess);
        CallerNetwork.of(properties, folder, CONNECT).during(() -> {
            client.set(CallerNetwork.client(ofThisProcess));
            CallerNetwork.applyTo(ofALibrary);
        });
        return client.get();
    }

    // TODO-CASE the proxy properties of the caller choose the proxy of an address as Java does
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "https.proxyHost=proxy https.proxyPort=8443 | https://server.example/ | proxy:8443",
        "https.proxyHost=proxy https.proxyPort=8443 | http://server.example/ | ",
        "https.proxyHost=proxy | https://server.example/ | proxy:443",
        "http.proxyHost=proxy | http://server.example/ | proxy:80",
        "proxyHost=any proxyPort=3128 | https://server.example/ | any:3128",
        "https.proxyHost=proxy proxyPort=3128 | https://server.example/ | proxy:3128",
        "https.proxyHost=proxy | https://localhost/ | ",
        "https.proxyHost=proxy http.nonProxyHosts=*.Example;server.* | https://build.example/ | ",
        "https.proxyHost=proxy http.nonProxyHosts=*.Example;server.* | https://server.test/ | ",
        "https.proxyHost=proxy http.nonProxyHosts=*.Example;server.* | https://127.0.0.1/ | ",
        "https.proxyHost=proxy http.nonProxyHosts=*.Example;server.* | https://build.test/ | proxy:443",
        "https.proxyHost=proxy http.nonProxyHosts= | https://localhost/ | proxy:443",
        "https.proxyHost=proxy https.proxyPort=65535 | https://server.example/ | proxy:65535",
        "https.proxyHost=proxy https.proxyPort=65536 | https://server.example/ | proxy:443",
        "https.proxyHost=proxy https.proxyPort=99999 proxyPort=3128 | https://server.example/ | proxy:3128",
        "https.proxyHost=proxy https.proxyPort=0 | https://server.example/ | proxy:443"})
    void theProxyIsTheOneOfTheCaller(String given, URI address, @Nullable String proxy) {
        Map<String, String> properties = Stream.of(given.split(" ")).map(property -> property.split("=", 2))
                .collect(Collectors.toMap(property -> property[0], property -> property[1].replace(';', '|')));
        HttpClient.Builder ofALibrary = HttpClient.newBuilder();

        HttpClient ofTheCall = clientDuring(properties, ofALibrary);

        try (HttpClient built = ofALibrary.build()) {
            for (HttpClient client : List.of(ofTheCall, built)) {
                Proxy chosen = client.proxy().orElseThrow().select(address).getFirst();
                assertEquals(proxy, chosen == Proxy.NO_PROXY ? null : chosen.address().toString().replace("/<unresolved>", ""));
            }
        }
    }

    // TODO-CASE a command has a client of its own only while it runs and only when a store or a proxy is given
    @Test
    void onlyWhatIsGivenChangesTheClientOfACommand() {
        HttpClient.Builder ofALibrary = HttpClient.newBuilder();

        assertSame(ofThisProcess, clientDuring(Map.of(), ofALibrary));
        assertSame(ofThisProcess, clientDuring(Map.of("javax.net.ssl.trustStoreCustom", "abc", "javax.net.ssl.keyStoreFolder", "abc"), ofALibrary));
        assertNotSame(ofThisProcess, clientDuring(Map.of("https.proxyHost", "proxy"), ofALibrary));
        assertSame(ofThisProcess, CallerNetwork.client(ofThisProcess), "the command is over");
    }

    // TODO-CASE a store that cannot be used is named by its property and the kind of its failure, never its password
    @Test
    void aStoreThatCannotBeUsedIsNamedWithoutItsPassword() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        try (OutputStream file = Files.newOutputStream(folder.resolve("private.p12"))) {
            store.store(file, "right".toCharArray());
        }
        Map<String, String> properties = Map.of("javax.net.ssl.trustStore", "private.p12", "javax.net.ssl.trustStorePassword", "wrong-password");

        KeyStoreUnusableException failure = assertThrows(KeyStoreUnusableException.class, () -> CallerNetwork.of(properties, folder, CONNECT));

        assertEquals("javax.net.ssl.trustStore", failure.property());
        assertEquals(IOException.class, failure.getCause().getClass());
        assertFalse(failure.getMessage().contains("wrong-password"));
    }

    // TODO-CASE the client of a call trusts the store the caller gave, found from the folder of the caller
    @Test
    void theClientOfACallTrustsTheStoreOfTheCaller() throws Exception {
        try (TlsStandIn server = new TlsStandIn(folder, _ -> new TlsStandIn.Reply(200, "{}"))) {
            String file = folder.relativize(server.trustStore()).toString();
            String password = new String(server.trustStorePassword());
            Map<String, String> properties = Map.of("javax.net.ssl.trustStore", file, "javax.net.ssl.trustStorePassword", password,
                    "javax.net.ssl.keyStore", file, "javax.net.ssl.keyStorePassword", password);
            HttpRequest request = HttpRequest.newBuilder(URI.create(server.base() + "/a")).build();
            AtomicInteger status = new AtomicInteger();

            CallerNetwork.of(properties, folder, CONNECT).during(() -> status.set(send(CallerNetwork.client(ofThisProcess), request)));

            assertEquals(200, status.get());
            assertThrows(SSLHandshakeException.class, () -> ofThisProcess.send(request, HttpResponse.BodyHandlers.discarding()));
        }
    }

    private static int send(HttpClient client, HttpRequest request) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    // TODO-CASE a connect time that is not positive is refused
    @Test
    void theConnectTimeIsPositive() {
        assertThrows(IllegalArgumentException.class, () -> CallerNetwork.of(Map.of(), folder, Duration.ZERO));
    }
}
