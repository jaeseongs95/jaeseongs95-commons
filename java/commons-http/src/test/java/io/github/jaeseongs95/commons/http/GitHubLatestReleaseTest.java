// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.github.jaeseongs95.commons.base.StableVersion;
import io.github.jaeseongs95.commons.http.DownloadException.Reason;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** The latest release of a repository, as a server of its own answers. */
@VeridgerKind("SEC")
@Timeout(120)
class GitHubLatestReleaseTest {
    private volatile int status = 200;
    private volatile String document = "";
    private HttpServer server;
    private HttpClient client;
    private URI latest;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/repos/owner/name/releases/latest", exchange -> {
            try (exchange) {
                byte[] body = document.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        latest = GitHubLatestRelease.latestOf(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"), "owner/name");
    }

    @AfterEach
    void stopServer() {
        client.shutdownNow();
        server.stop(0);
    }

    private GitHubLatestRelease reader(long maxBytes) {
        BoundedDownloader downloads = new BoundedDownloader(client,
                new BoundedDownloader.Policy(BoundedDownloader.UriRule.httpOrHttps(Set.of("127.0.0.1")), 0, Duration.ofMinutes(2), null, Map.of()));
        // a mapper that refuses unknown fields: the document of the API has many
        JsonMapper strict = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        return new GitHubLatestRelease(downloads, strict, latest, maxBytes);
    }

    private GitHubLatestRelease.Release fetch() throws IOException {
        return reader(64 * 1024).fetch();
    }

    private static String release(String tag, String page, String assets) {
        return "{\"tag_name\":\"" + tag + "\",\"html_url\":\"" + page + "\",\"body\":\"Schema-Version: 99999999999999999\",\"draft\":false,\"prerelease\":false,"
                + "\"assets\":" + assets + "}";
    }

    // TODO-CASE a release gives its tag, version, page and files, and an entry without a name or an address is left out
    @Test
    void readsTheRelease() throws IOException {
        document = release("v4.3.1", "https://github.com/owner/name/releases/tag/v4.3.1",
                "[{\"name\":\"tool.jar\",\"browser_download_url\":\" https://github.com/owner/name/tool.jar \",\"size\":13,\"id\":7},null,"
                        + "{\"name\":\"no-address\",\"size\":1},{\"browser_download_url\":\"https://github.com/x\",\"size\":1}]");

        assertEquals(new GitHubLatestRelease.Release("v4.3.1", new StableVersion(4, 3, 1), Optional.of(URI.create("https://github.com/owner/name/releases/tag/v4.3.1")),
                List.of(new GitHubLatestRelease.Asset("tool.jar", URI.create("https://github.com/owner/name/tool.jar"), 13))), fetch());

        document = release("4.3.1", "", "null");
        assertEquals(List.of(), fetch().assets());
    }

    // TODO-CASE a page address that is no usable http or https link is left out
    @Test
    void leavesOutAPageThatIsNoLink() throws IOException {
        for (String page : List.of("javascript:alert(1)", "not a uri", "", "https://user:pass@github.com/x", "https://github.com\\\\x", "https://github.com/\\u202Ex",
                "file:///etc/passwd", "/relative")) {
            document = release("v4.3.1", page, "[]");

            assertEquals(Optional.empty(), fetch().page(), page);
        }
    }

    // TODO-CASE a draft, a prerelease and a document that does not say it is neither are refused
    @Test
    void refusesWhatIsNoStableRelease() {
        for (String flags : List.of("\"draft\":true,\"prerelease\":false", "\"draft\":false,\"prerelease\":true", "\"draft\":false", "\"prerelease\":false")) {
            document = "{\"tag_name\":\"v4.3.1\"," + flags + ",\"assets\":[]}";

            IOException refused = assertThrows(IOException.class, this::fetch, flags);
            assertTrue(refused.getMessage().contains("stable"), refused.getMessage());
        }
    }

    // TODO-CASE a document that cannot be read, a tag that is no version and a refused status fail the request
    @Test
    void refusesWhatCannotBeRead() {
        for (String text : List.of("{not-json", "null", "", release("nightly-build", "", "[]"), "{\"draft\":false,\"prerelease\":false}",
                release("v4.3.1", "", "[{\"name\":\"a\",\"browser_download_url\":\"https://[::1\",\"size\":1}]"),
                release("v4.3.1", "", "[{\"name\":\"a\",\"browser_download_url\":\"https://github.com/a\"}]"))) {
            document = text;

            assertThrows(IOException.class, this::fetch, text);
        }
        status = 503;
        assertEquals(503, assertThrows(DownloadException.class, this::fetch).status());
    }

    // TODO-CASE a file name that is listed twice, without regard to case, is refused
    @Test
    void refusesANameThatIsListedTwice() {
        document = release("v4.3.1", "", "[{\"name\":\"tool.jar\",\"browser_download_url\":\"https://github.com/a\",\"size\":1},"
                + "{\"name\":\"TOOL.jar\",\"browser_download_url\":\"https://github.com/b\",\"size\":1}]");

        IOException refused = assertThrows(IOException.class, this::fetch);
        assertTrue(refused.getMessage().contains("twice"), refused.getMessage());
    }

    // TODO-CASE a release document above the limit of the caller is not taken
    @Test
    void takesNoDocumentAboveTheLimit() {
        document = release("v4.3.1", "", "[]");

        assertEquals(Reason.SIZE_LIMIT_EXCEEDED, assertThrows(DownloadException.class, () -> reader(16).fetch()).reason());
        assertThrows(IllegalArgumentException.class, () -> reader(0));
    }

    // TODO-CASE the address of the latest release is made from a repository of the one form only
    @Test
    void makesTheAddressFromARepository() {
        assertEquals(URI.create("https://api.github.com/repos/owner/name/releases/latest"),
                GitHubLatestRelease.latestOf(URI.create("https://api.github.com"), "owner/name"));
        for (String repository : List.of("owner", "owner/..", "owner/name/x", "owner/name?x")) {
            assertThrows(IllegalArgumentException.class, () -> GitHubLatestRelease.latestOf(URI.create("https://api.github.com"), repository), repository);
        }
    }
}
