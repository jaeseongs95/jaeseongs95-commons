// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.SSLContext;

import com.sun.net.httpserver.HttpServer;

import io.github.jaeseongs95.commons.http.BoundedDownloader;
import io.github.jaeseongs95.commons.http.DownloadException;
import io.github.jaeseongs95.commons.http.PinnedHttpGet;

public final class Main {
    private static final Duration LIMIT = Duration.ofMinutes(1);

    public static void main(String[] args) throws IOException {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        HttpServer server = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "hello from the stand-in".getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            download(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"));
            // The name resolves nowhere: the answer can only come from the address that was handed over.
            URI named = URI.create("http://pinned.invalid:" + server.getAddress().getPort() + "/");
            PinnedHttpGet.Response response = new PinnedHttpGet(Main::tls).get(named, List.of(loopback), Map.of(), LIMIT, 1024);
            System.out.println("e2e.pinned.status=" + response.status());
            System.out.println("e2e.pinned.body=" + new String(response.body(), StandardCharsets.UTF_8));
        } finally {
            server.stop(0);
        }
    }

    private static void download(URI url) throws DownloadException {
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).build();
        BoundedDownloader.Policy policy = new BoundedDownloader.Policy(BoundedDownloader.UriRule.httpOrHttps(Set.of("127.0.0.1")), 0, LIMIT, null, Map.of());
        try (client) {
            BoundedDownloader downloader = new BoundedDownloader(client, policy);
            System.out.println("e2e.download=" + new String(downloader.bytes(url, 1024), StandardCharsets.UTF_8));
            try {
                downloader.bytes(url, 4);
                System.out.println("e2e.download.bounded=false");
            } catch (DownloadException refused) {
                System.out.println("e2e.download.bounded=true");
            }
        }
    }

    private static SSLContext tls() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
