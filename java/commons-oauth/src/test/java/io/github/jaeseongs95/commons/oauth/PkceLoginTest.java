// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.WebAddress;
import io.github.jaeseongs95.commons.http.LoopbackCallbacks;
import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.StubHttpClient;
import io.github.jaeseongs95.commons.test.StubHttpServer.Reply;

/** The sign-in with PKCE against a stub server: what is reused, refreshed and asked again, which addresses are refused and what a failure tells. */
@VeridgerKind("UNIT")
class PkceLoginTest {

    private static final Duration PATIENCE = Duration.ofSeconds(30);
    private static final Duration MARGIN = Duration.ofSeconds(30);
    private static final int MAX_BYTES = 256 * 1024;
    private static final String REDIRECT = "http://127.0.0.1:1/callback";

    @TempDir
    Path root;

    private final LoopbackCallbacks<String> callbacks = new LoopbackCallbacks<>();
    private final RecordingNotices notices = new RecordingNotices();
    private final List<URI> opened = new CopyOnWriteArrayList<>();
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private StubAuthorizationServer server;
    private Path folder;

    @BeforeEach
    void start() throws IOException {
        server = new StubAuthorizationServer();
        folder = TestFolders.directory(root, "home");
    }

    @AfterEach
    void stop() {
        server.close();
        http.shutdownNow();
    }

    /** Everything of a sign-in that a test changes. */
    private final class Setup {
        private Clock clock = Clock.systemUTC();
        private Duration requestTime = PATIENCE;
        private Supplier<HttpClient> connections = () -> http;
        private PkceLogin.Browser browser = this::redirect;
        private final Path directory = folder;
        private @Nullable FaultProtection protection;

        private void redirect(URI address) {
            opened.add(address);
            Map<String, String> query = LoopbackCallbacks.parameters(address.getRawQuery());
            callbacks.receive("GET", "code=good-code&state=" + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8));
        }

        PkceLogin<String> build() throws IOException {
            TokenCache cache = protection == null ? TestFolders.cache(directory) : TestFolders.cache(directory, protection, TestFolders.LOCK_WAIT);
            return new PkceLogin<>(new PkceLogin.Client("program-cli", "Program CLI"), new PkceLogin.Limits(requestTime, PATIENCE, MARGIN, MAX_BYTES, 3), cache,
                    WebAddress::isAllowed, callbacks, () -> REDIRECT, browser, connections, clock, new SecureRandom());
        }

        String login(URI resource) throws IOException {
            return build().login(resource, "answers", notices);
        }
    }

    private String login() throws IOException {
        return new Setup().login(server.endpoint("/mcp"));
    }

    private static void assertFails(Setup setup, URI resource, OAuthLoginException.Kind kind) {
        assertThatThrownBy(() -> setup.login(resource)).isInstanceOfSatisfying(OAuthLoginException.class, failure -> assertThat(failure.kind()).isEqualTo(kind));
    }

    private void assertMetadataFails() {
        assertFails(new Setup(), server.endpoint("/mcp"), OAuthLoginException.Kind.METADATA_FAILED);
    }

    private void seed(String accessToken, String refreshToken, @Nullable Long expiresAt, String tokenEndpoint) throws IOException {
        String resource = server.origin() + "/mcp";
        try (TokenCache.Locked locked = TestFolders.cache(folder).lock(resource, resource, server.origin())) {
            locked.write(new TokenCache.Entry(resource, resource, server.origin(), "client-seed", REDIRECT, tokenEndpoint, accessToken, refreshToken, expiresAt));
        }
    }

    private List<Path> tokenRecords() throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.filter(path -> path.getFileName().toString().startsWith("token-")).toList();
        }
    }

    // TODO-CASE A first sign-in registers the client, asks with S256 PKCE and the resource, and the next sign-in reuses the token without a request.
    @Test
    void signsInAndReusesTheCachedToken() throws IOException {
        assertThat(login()).isEqualTo("access-1");

        Map<String, String> asked = LoopbackCallbacks.parameters(opened.getFirst().getRawQuery());
        Map<String, String> exchanged = server.tokenRequests().getFirst();
        assertThat(asked).containsEntry("response_type", "code").containsEntry("client_id", "client-1").containsEntry("redirect_uri", REDIRECT)
                .containsEntry("resource", server.origin() + "/mcp").containsEntry("code_challenge_method", "S256").containsEntry("scope", "offline_access");
        assertThat(asked.get("code_challenge"))
                .isEqualTo(Base64.getUrlEncoder().withoutPadding().encodeToString(Digests.sha256(exchanged.get("code_verifier").getBytes(StandardCharsets.US_ASCII))));
        assertThat(exchanged).containsEntry("grant_type", "authorization_code").containsEntry("code", "good-code")
                .containsEntry("resource", server.origin() + "/mcp");
        assertThat(new String(server.requests("/register").getFirst().body(), StandardCharsets.UTF_8)).isEqualTo("{\"client_name\":\"Program CLI\","
                + "\"redirect_uris\":[\"" + REDIRECT + "\"],\"grant_types\":[\"authorization_code\",\"refresh_token\"],"
                + "\"response_types\":[\"code\"],\"token_endpoint_auth_method\":\"none\"}");
        assertThat(String.join("\n", notices.texts)).doesNotContain("access-1").doesNotContain("refresh-1");

        int requests = server.requests("/register").size() + server.requests("/token").size();
        assertThat(login()).isEqualTo("access-1");
        assertThat(server.requests("/register").size() + server.requests("/token").size()).isEqualTo(requests);
        assertThat(opened).hasSize(1);
    }

    // TODO-CASE A token that ends within the margin is refreshed with the newest refresh token, and a refresh without one keeps the previous.
    @Test
    void refreshRotatesAndKeepsThePreviousRefreshToken() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        server.routes.put("/token", _ -> switch (calls.incrementAndGet()) {
            case 1 -> Reply.json(200, StubAuthorizationServer.token("access-one", "refresh-one", 1));
            case 2 -> Reply.json(200, StubAuthorizationServer.token("access-two", "refresh-two", 1));
            case 3 -> Reply.json(200, StubAuthorizationServer.token("access-three", null, 1));
            default -> Reply.json(200, StubAuthorizationServer.token("access-four", "refresh-four", 3600));
        });

        assertThat(List.of(login(), login(), login(), login())).containsExactly("access-one", "access-two", "access-three", "access-four");

        assertThat(server.tokenRequests().stream().skip(1).map(request -> request.get("refresh_token")))
                .containsExactly("refresh-one", "refresh-two", "refresh-two");
        assertThat(server.tokenRequests().get(1)).containsEntry("grant_type", "refresh_token").containsEntry("resource", server.origin() + "/mcp");
        assertThat(server.requests("/register")).hasSize(1);
        assertThat(opened).hasSize(1);
    }

    // TODO-CASE A cached token is used while it lasts longer than the margin; no end, the margin exactly and the last instant are refreshed.
    @Test
    void theMarginDecidesWhetherACachedTokenIsUsed() throws IOException {
        Instant now = Instant.parse("2030-01-01T00:00:00Z");
        Setup setup = new Setup();
        setup.clock = Clock.fixed(now, ZoneOffset.UTC);
        seed("kept", "refresh", now.plus(MARGIN).toEpochMilli() + 1, server.origin() + "/token");
        assertThat(setup.login(server.endpoint("/mcp"))).isEqualTo("kept");

        seed("margin", "refresh", now.plus(MARGIN).toEpochMilli(), server.origin() + "/token");
        assertThat(setup.login(server.endpoint("/mcp"))).isEqualTo("access-1");

        seed("endless", "refresh", null, server.origin() + "/token");
        assertThat(setup.login(server.endpoint("/mcp"))).isEqualTo("access-2");

        seed("last", "refresh", Long.MAX_VALUE, server.origin() + "/token");
        setup.clock = Clock.fixed(Instant.MAX, ZoneOffset.UTC);
        assertThat(setup.login(server.endpoint("/mcp"))).isEqualTo("access-3");
        assertThat(opened).isEmpty();
        assertThat(notices.problems).isEmpty();
    }

    // TODO-CASE An ended grant signs in again with a new registration.
    @Test
    void anEndedGrantSignsInAgain() throws IOException {
        seed("old", "ended", 1L, server.origin() + "/token");
        server.routes.put("/token", request -> new String(request.body(), StandardCharsets.UTF_8).contains("grant_type=refresh_token")
                ? Reply.json(400, "{\"error\":\"invalid_grant\"}")
                : Reply.json(200, StubAuthorizationServer.token("access-new", "refresh-new", 3600)));

        assertThat(login()).isEqualTo("access-new");
        assertThat(server.requests("/register")).hasSize(1);
        assertThat(opened).hasSize(1);
    }

    // TODO-CASE A refresh that fails for another reason keeps the cached tokens and opens no browser.
    @Test
    void anotherRefusalOfARefreshKeepsTheTokens() throws IOException {
        seed("old", "kept", 1L, server.origin() + "/token");
        for (Reply refusal : List.of(Reply.json(503, "{\"error\":\"temporarily_unavailable\"}"), Reply.json(400, "{\"error\":\"invalid_client\"}"))) {
            server.routes.put("/token", _ -> refusal);
            assertFails(new Setup(), server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        }
        assertThat(opened).isEmpty();
        assertThat(server.requests("/register")).isEmpty();
        assertThat(notices.problems).containsExactly(PkceLogin.Problem.REFRESH, PkceLogin.Problem.REFRESH);

        server.routes.remove("/token");
        assertThat(login()).isEqualTo("access-1");
        assertThat(server.tokenRequests().getLast()).containsEntry("refresh_token", "kept");
    }

    // TODO-CASE Another token endpoint, an unusable one or no refresh token signs in afresh without a refresh.
    @Test
    void aRefreshGoesOnlyToTheSameEndpointWithARefreshToken() throws IOException {
        List<List<String>> cases = List.of(List.of(server.origin() + "/elsewhere", "refresh"), List.of("not a uri", "refresh"),
                List.of(server.origin() + "/token", " "));
        for (List<String> one : cases) {
            seed("old", one.get(1), 1L, one.get(0));
            login();
        }
        assertThat(server.tokenRequests()).extracting(request -> request.get("grant_type"))
                .containsExactly("authorization_code", "authorization_code", "authorization_code");
        assertThat(opened).hasSize(3);
    }

    // TODO-CASE Two sign-ins at once refresh once: the second waits for the lock and uses the token of the first.
    @Test
    void concurrentSignInsRefreshOnce() throws Exception {
        seed("old", "refresh", 1L, server.origin() + "/token");
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        server.routes.put("/token", _ -> {
            asked.countDown();
            try {
                answer.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return Reply.json(200, StubAuthorizationServer.token("shared", "next", 3600));
        });
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> first = pool.submit(this::login);
            AtomicReference<@Nullable Thread> other = new AtomicReference<>();
            try {
                assertThat(asked.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();
                Future<String> second = pool.submit(() -> {
                    other.set(Thread.currentThread());
                    return login();
                });
                Awaiting.until(() -> {
                    Thread waiting = other.get();
                    return waiting != null && JsonFaults.waitsForAFileLock(waiting);
                }, PATIENCE, "the second sign-in waits for the lock");
                answer.countDown();
                assertThat(second.get(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isEqualTo("shared");
            } finally {
                answer.countDown();
            }
            assertThat(first.get(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isEqualTo("shared");
        }
        assertThat(server.requests("/token")).hasSize(1);
    }

    // TODO-CASE Each resource has its own credential, and the root and an empty path of a resource are the root of its metadata.
    @Test
    void resourcesAreKeptApart() throws IOException {
        assertThat(new Setup().login(server.endpoint("/mcp"))).isEqualTo("access-1");
        assertThat(new Setup().login(server.endpoint("/other"))).isEqualTo("access-2");
        assertThat(new Setup().login(server.endpoint("/mcp"))).isEqualTo("access-1");
        assertThat(new Setup().login(server.endpoint("/"))).isEqualTo("access-3");
        assertThat(server.paths()).contains(StubAuthorizationServer.RESOURCE_METADATA);
        assertThat(new Setup().login(URI.create(server.origin()))).isEqualTo("access-4");
    }

    // TODO-CASE A damaged cached record is a miss that signs in again.
    @Test
    void aDamagedRecordSignsInAgain() throws IOException {
        login();
        Files.writeString(tokenRecords().getFirst(), "not json");

        assertThat(login()).isEqualTo("access-2");
        assertThat(opened).hasSize(2);
    }

    // TODO-CASE offline_access is asked for only when the server advertises it.
    @Test
    void offlineAccessIsAskedOnlyWhenAdvertised() throws IOException {
        for (String scopes : new @Nullable String[] {"\"openid\"", "", null}) {
            server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> Reply.json(200, server.serverDocument(scopes)));
            new Setup().login(server.endpoint("/scopes-" + opened.size()));
        }
        assertThat(opened).hasSize(3).allSatisfy(address -> assertThat(LoopbackCallbacks.parameters(address.getRawQuery())).doesNotContainKey("scope"));
    }

    // TODO-CASE The resource metadata falls back to the origin when the path has none or names no server, and fails when both do.
    @Test
    void theResourceMetadataFallsBackToTheOrigin() throws IOException {
        String path = StubAuthorizationServer.RESOURCE_METADATA + "/mcp";
        server.routes.put(StubAuthorizationServer.RESOURCE_METADATA, _ -> Reply.json(200, server.resourceDocument(server.origin() + "/mcp")));
        for (Reply unusable : List.of(Reply.json(404, "{}"), Reply.json(200, "{\"resource\":\"x\"}"), Reply.json(200, "{\"authorization_servers\":[]}"))) {
            server.routes.put(path, _ -> unusable);
            folder = TestFolders.directory(root, "fallback-" + server.requests(path).size());
            assertThat(login()).startsWith("access-");
        }
        server.routes.put(StubAuthorizationServer.RESOURCE_METADATA, _ -> Reply.json(200, "{\"authorization_servers\":[]}"));
        assertMetadataFails();
    }

    // TODO-CASE The metadata of an issuer with a path is asked before the origins, and a missing one falls back.
    @Test
    void theServerMetadataOfAnIssuerWithAPath() throws IOException {
        for (String issuer : List.of("/tenant", "/tenant/")) {
            server.routes.put(StubAuthorizationServer.RESOURCE_METADATA + "/mcp",
                    _ -> Reply.json(200, "{\"resource\":\"" + server.origin() + "/mcp\",\"authorization_servers\":[\"" + server.origin() + issuer + "\"]}"));
            server.routes.put(StubAuthorizationServer.SERVER_METADATA + "/tenant", _ -> Reply.json(200, StubAuthorizationServer
                    .serverDocument(server.origin() + issuer, server.origin() + "/authorize", server.origin() + "/token", server.origin() + "/register", null)));
            folder = TestFolders.directory(root, "tenant-" + opened.size());
            assertThat(login()).startsWith("access-");
        }
        assertThat(server.requests(StubAuthorizationServer.SERVER_METADATA)).isEmpty();

        server.routes.remove(StubAuthorizationServer.SERVER_METADATA + "/tenant");
        server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> Reply.json(200, StubAuthorizationServer
                .serverDocument(server.origin() + "/tenant/", server.origin() + "/authorize", server.origin() + "/token", server.origin() + "/register", null)));
        folder = TestFolders.directory(root, "tenant-fallback");
        assertThat(login()).startsWith("access-");
    }

    // TODO-CASE Server metadata without an issuer is taken; without an endpoint, with an unlisted issuer, an error or broken JSON it is not.
    @Test
    void serverMetadataMustBeCompleteAndOfAListedIssuer() throws IOException {
        String endpoints = "\"authorization_endpoint\":\"%1$s/authorize\",\"token_endpoint\":\"%1$s/token\"".formatted(server.origin());
        List<Reply> unusable = List.of(Reply.json(200, "{" + endpoints + "}"),
                Reply.json(200, "{\"registration_endpoint\":\"" + server.origin() + "/register\"}"),
                Reply.json(200, StubAuthorizationServer.serverDocument("http://127.0.0.1:1/other", server.origin() + "/authorize", server.origin() + "/token",
                        server.origin() + "/register", null)),
                Reply.json(500, "{}"), Reply.json(304, ""), Reply.json(201, server.serverDocument(null)), Reply.json(200, "{broken"), Reply.json(200, "null"));
        for (Reply reply : unusable) {
            server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> reply);
            assertMetadataFails();
        }
        assertThat(server.requests("/register")).isEmpty();
        assertThat(opened).isEmpty();

        String complete = "{" + endpoints + ",\"registration_endpoint\":\"" + server.origin() + "/register\"}";
        server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> Reply.json(200, complete));
        assertThat(login()).isEqualTo("access-1");
    }

    // TODO-CASE A resource document without a resource, with a null server, of another origin or with a fragment is refused.
    @Test
    void theResourceDocumentMustDescribeTheRequestedOrigin() {
        String secure = server.origin().replace("http://", "https://");
        List<String> unusable = List.of("{\"authorization_servers\":[\"" + server.origin() + "\"]}",
                "{\"resource\":\"" + server.origin() + "/mcp\",\"authorization_servers\":[null]}",
                server.resourceDocument("http://127.0.0.1:1/mcp"), server.resourceDocument(secure + "/mcp"), server.resourceDocument(server.origin() + "/mcp#part"),
                "{broken");
        for (String document : unusable) {
            server.routes.put(StubAuthorizationServer.RESOURCE_METADATA + "/mcp", _ -> Reply.json(200, document));
            assertMetadataFails();
        }
        assertThat(server.requests("/register")).isEmpty();
    }

    // TODO-CASE A file, plain http to another host or user information in an endpoint or issuer is refused before a request or the browser.
    @Test
    void addressesThatAreNotAllowedAreRefused() {
        String good = server.origin();
        String userInfo = good.replace("http://", "http://user@");
        List<String> documents = new ArrayList<>();
        for (String bad : List.of("file:///etc/passwd", "http://0.0.0.0/x", userInfo + "/x", "http://auth.example/x")) {
            documents.add(StubAuthorizationServer.serverDocument(good, bad, good + "/token", good + "/register", null));
            documents.add(StubAuthorizationServer.serverDocument(good, good + "/authorize", bad, good + "/register", null));
            documents.add(StubAuthorizationServer.serverDocument(good, good + "/authorize", good + "/token", bad, null));
            documents.add(StubAuthorizationServer.serverDocument(bad, good + "/authorize", good + "/token", good + "/register", null));
        }
        for (String document : documents) {
            server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> Reply.json(200, document));
            assertMetadataFails();
        }
        assertThat(server.requests("/register")).isEmpty();
        assertThat(opened).isEmpty();
    }

    // TODO-CASE Up to three redirects of every redirect status are followed, relative or to loopback, and a fourth is not.
    @Test
    void redirectsAreFollowedUpToTheLimit() throws IOException {
        String start = StubAuthorizationServer.RESOURCE_METADATA + "/mcp";
        for (int status : List.of(301, 302, 303, 307, 308)) {
            server.routes.put(start, _ -> new Reply(status, new byte[0], Map.of("Location", "/r1")));
            server.routes.put("/r1", _ -> new Reply(status, new byte[0], Map.of("Location", server.origin() + "/r2")));
            server.routes.put("/r2", _ -> new Reply(status, new byte[0], Map.of("Location", "r3")));
            server.routes.put("/r3", _ -> Reply.json(200, server.resourceDocument(server.origin() + "/mcp")));
            folder = TestFolders.directory(root, "redirect-" + status);
            assertThat(login()).startsWith("access-");
        }
        server.routes.put("/r3", _ -> Reply.redirect("/r4"));
        assertMetadataFails();
        assertThat(server.requests("/r4")).isEmpty();
    }

    // TODO-CASE A redirect to user information, plain http elsewhere, a fragment, a non-URI or without a Location is not followed.
    @Test
    void redirectsThatAreNotAllowedAreNotFollowed() {
        String start = StubAuthorizationServer.RESOURCE_METADATA + "/mcp";
        String userInfo = server.origin().replace("http://", "http://user@");
        for (String location : List.of(userInfo + "/next", "http://auth.example/next", "/next#part", "::")) {
            server.routes.put(start, _ -> Reply.redirect(location));
            assertMetadataFails();
        }
        server.routes.put(start, _ -> Reply.json(302, ""));
        assertMetadataFails();
        assertThat(server.requests("/next")).isEmpty();
    }

    // TODO-CASE A metadata document and a registration answer of the largest size are read, and one byte more is refused.
    @Test
    void answersAreReadUpToTheLimit() throws IOException {
        String document = server.resourceDocument(server.origin() + "/mcp");
        String start = StubAuthorizationServer.RESOURCE_METADATA + "/mcp";
        server.routes.put(start, _ -> Reply.json(200, document + " ".repeat(MAX_BYTES + 1 - document.length())));
        assertMetadataFails();

        String registration = "{\"client_id\":\"client-big\"}";
        server.routes.put(start, _ -> Reply.json(200, document + " ".repeat(MAX_BYTES - document.length())));
        server.routes.put("/register", _ -> Reply.json(201, registration + " ".repeat(MAX_BYTES + 1 - registration.length())));
        assertFails(new Setup(), server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        assertThat(opened).isEmpty();

        server.routes.put("/register", _ -> Reply.json(201, registration + " ".repeat(MAX_BYTES - registration.length())));
        assertThat(login()).isEqualTo("access-1");
    }

    // TODO-CASE A registration without a client id or with a refusal fails before the browser, and so does a token answer without a token.
    @Test
    void badAnswersToRegistrationAndTokenRequestsFail() {
        for (Reply reply : List.of(Reply.json(201, "{}"), Reply.json(201, "{\"client_id\":\" \"}"), Reply.json(201, "null"), Reply.redirect("/elsewhere"),
                Reply.json(500, "{}"))) {
            server.routes.put("/register", _ -> reply);
            assertFails(new Setup(), server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        }
        assertThat(opened).isEmpty();

        server.routes.remove("/register");
        for (String body : List.of("{\"token_type\":\"Bearer\"}", "{\"access_token\":\" \",\"token_type\":\"Bearer\"}", "null")) {
            server.routes.put("/token", _ -> Reply.json(200, body));
            assertFails(new Setup(), server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        }
    }

    // TODO-CASE A redirect with an error, without a code, with a blank one or with both fails and exchanges nothing.
    @Test
    void aRedirectWithoutACodeFails() {
        for (String outcome : List.of("error=access_denied", "", "code=+", "error=x&code=c")) {
            Setup setup = new Setup();
            setup.browser = address -> callbacks.receive("GET",
                    outcome + "&state=" + URLEncoder.encode(LoopbackCallbacks.parameters(address.getRawQuery()).get("state"), StandardCharsets.UTF_8));
            assertFails(setup, server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        }
        assertThat(server.requests("/token")).isEmpty();
    }

    // TODO-CASE An interrupt while the redirect is awaited fails the sign-in and stays set.
    @Test
    void anInterruptIsKept() {
        Setup setup = new Setup();
        setup.browser = _ -> Thread.currentThread().interrupt();
        boolean restored;
        try {
            assertFails(setup, server.endpoint("/mcp"), OAuthLoginException.Kind.FAILED);
        } finally {
            restored = Thread.interrupted();
        }
        assertThat(restored).isTrue();
        assertThat(notices.problems).containsExactly(PkceLogin.Problem.INTERRUPTED);
    }

    // TODO-CASE An answer whose body never ends fails the sign-in when the time of a request is over, at every step.
    @Test
    void anAnswerThatNeverEndsFails() {
        byte[] start = "{".getBytes(StandardCharsets.UTF_8);
        Map<String, OAuthLoginException.Kind> steps = Map.of(StubAuthorizationServer.RESOURCE_METADATA + "/mcp", OAuthLoginException.Kind.METADATA_FAILED,
                "/register", OAuthLoginException.Kind.FAILED, "/token", OAuthLoginException.Kind.FAILED);
        for (Map.Entry<String, OAuthLoginException.Kind> step : steps.entrySet()) {
            server.routes.clear();
            server.routes.put(step.getKey(), _ -> Reply.stalled("/register".equals(step.getKey()) ? 201 : 200, start));
            Setup setup = new Setup();
            setup.requestTime = Duration.ofSeconds(2);
            int before = server.requests(step.getKey()).size();
            assertFails(setup, server.endpoint("/mcp"), step.getValue());
            assertThat(server.requests(step.getKey())).as(step.getKey()).hasSize(before + 1);
        }
    }

    // TODO-CASE The redirects of one document share the time of one request.
    @Test
    void redirectsShareTheTimeOfOneRequest() {
        List<URI> asked = new CopyOnWriteArrayList<>();
        Duration time = Duration.ofMillis(300);
        try (HttpClient slow = new StubHttpClient(uri -> {
            asked.add(uri);
            try {
                Awaiting.hang(time);
            } catch (InterruptedException impossible) {
                throw new AssertionError(impossible);
            }
            return new StubHttpClient.Reply(302, Map.of("Location", List.of("/moved-once")), new byte[0]);
        })) {
            Setup setup = new Setup();
            setup.requestTime = time;
            setup.connections = () -> slow;

            assertFails(setup, URI.create("https://mcp.example/mcp"), OAuthLoginException.Kind.METADATA_FAILED);
        }
        assertThat(asked).hasSize(1);
    }

    // TODO-CASE A remote resource needs https for its resource, issuer and every endpoint, loopback included.
    @Test
    void aRemoteResourceNeedsHttpsEverywhere() {
        String remote = "https://auth.example";
        for (List<String> one : plainHttpSomewhere(remote)) {
            List<URI> asked = new CopyOnWriteArrayList<>();
            Setup setup = new Setup();
            try (HttpClient client = remoteServer(asked, one)) {
                setup.connections = () -> client;
                assertFails(setup, URI.create("https://mcp.example/mcp"), OAuthLoginException.Kind.METADATA_FAILED);
            }
            assertThat(asked).isNotEmpty().allSatisfy(uri -> assertThat(uri.getScheme()).isEqualTo("https"));
        }
        assertThat(opened).isEmpty();

        List<URI> asked = new CopyOnWriteArrayList<>();
        Setup setup = new Setup();
        setup.browser = address -> {
            opened.add(address);
            callbacks.receive("GET", "error=access_denied&state=" + LoopbackCallbacks.parameters(address.getRawQuery()).get("state"));
        };
        try (HttpClient client = remoteServer(asked, List.of("https://mcp.example/mcp", remote, remote + "/authorize?tenant=acme", remote + "/token", remote + "/register"))) {
            setup.connections = () -> client;
            assertFails(setup, URI.create("https://mcp.example/mcp"), OAuthLoginException.Kind.FAILED);
        }
        assertThat(opened).singleElement().satisfies(address -> assertThat(address.toString()).startsWith("https://auth.example/authorize?tenant=acme&"));
        assertThat(asked).allSatisfy(uri -> assertThat(uri.getScheme()).isEqualTo("https"));
    }

    /** The addresses of a remote resource, each set with plain http on loopback in one place. */
    private static List<List<String>> plainHttpSomewhere(String remote) {
        String local = "http://127.0.0.1:9";
        return List.of(
                List.of(local + "/mcp", remote, remote + "/authorize", remote + "/token", remote + "/register"),
                List.of("https://mcp.example/mcp", local, remote + "/authorize", remote + "/token", remote + "/register"),
                List.of("https://mcp.example/mcp", remote, local + "/authorize", remote + "/token", remote + "/register"),
                List.of("https://mcp.example/mcp", remote, remote + "/authorize", local + "/token", remote + "/register"),
                List.of("https://mcp.example/mcp", remote, remote + "/authorize", remote + "/token", local + "/register"));
    }

    private static HttpClient remoteServer(List<URI> asked, List<String> addresses) {
        return new StubHttpClient(uri -> {
            asked.add(uri);
            if ("/register".equals(uri.getPath())) {
                return new StubHttpClient.Reply(201, Map.of(), "{\"client_id\":\"client-remote\"}".getBytes(StandardCharsets.UTF_8));
            }
            String body = uri.getPath().startsWith(StubAuthorizationServer.RESOURCE_METADATA)
                    ? "{\"resource\":\"" + addresses.get(0) + "\",\"authorization_servers\":[\"" + addresses.get(1) + "\"]}"
                    : StubAuthorizationServer.serverDocument(addresses.get(1), addresses.get(2), addresses.get(3), addresses.get(4), null);
            return StubHttpClient.Reply.ok(body.getBytes(StandardCharsets.UTF_8));
        });
    }

    // TODO-CASE Endpoints lose the default port of their scheme and keep any other, and an IPv6 host keeps its brackets.
    @Test
    void endpointsAreInNormalForm() throws IOException {
        Map<String, String> cases = Map.of("https://auth.example.test:443/authorize", "https://auth.example.test/authorize?",
                "https://auth.example.test:8443/authorize", "https://auth.example.test:8443/authorize?", "https://auth.example.test:80/authorize",
                "https://auth.example.test:80/authorize?", "http://127.0.0.1:80/authorize", "http://127.0.0.1/authorize?", "http://127.0.0.1:443/authorize",
                "http://127.0.0.1:443/authorize?", "http://[::1]:80/authorize", "http://[::1]/authorize?", "HTTPS://Auth.Example.Test/a/../authorize?tenant=acme",
                "https://auth.example.test/authorize?tenant=acme&");
        for (Map.Entry<String, String> one : cases.entrySet()) {
            server.routes.put(StubAuthorizationServer.SERVER_METADATA, _ -> Reply.json(200, StubAuthorizationServer
                    .serverDocument(server.origin(), one.getKey(), server.origin() + "/token", server.origin() + "/register", null)));
            folder = TestFolders.directory(root, "normal-" + opened.size());
            login();
            assertThat(opened.getLast().toASCIIString()).as(one.getKey()).startsWith(one.getValue());
        }
    }

    // TODO-CASE When the cache cannot be used the sign-in goes on, says so once with the folder and the reason, and stores nothing.
    @Test
    void anUnusableCacheIsToldOnceAndNothingIsStored() throws IOException {
        seed("cached", "refresh", Long.MAX_VALUE, server.origin() + "/token");
        Consumer<String> denied = name -> {
            if (name.startsWith("index-")) {
                throw new SecurityException("read denied");
            }
        };
        Consumer<String> unsupported = name -> {
            if (name.startsWith("index-")) {
                throw new UnsupportedOperationException();
            }
        };
        Map<String, Consumer<String>> faults = Map.of("read denied", denied, "UnsupportedOperationException", unsupported);
        for (Map.Entry<String, Consumer<String>> fault : faults.entrySet()) {
            notices.cacheReasons.clear();
            Setup setup = new Setup();
            setup.protection = new FaultProtection(_ -> {
            }, fault.getValue());
            List<Path> before = tokenRecords();

            assertThat(setup.login(server.endpoint("/mcp"))).startsWith("access-");

            assertThat(notices.cacheReasons).containsExactly(fault.getKey());
            assertThat(notices.cacheFolders).contains(folder.toAbsolutePath());
            assertThat(tokenRecords()).isEqualTo(before);
        }
        assertThat(login()).isEqualTo("cached");
    }

    // TODO-CASE A cache that cannot be written or invalidated is told once and the sign-in still gives its token.
    @Test
    void aFailingWriteOrInvalidationStillSignsIn() throws IOException {
        Setup writing = new Setup();
        writing.protection = new FaultProtection(_ -> {
        }, name -> {
            if (name.startsWith("token-")) {
                throw new UnsupportedOperationException("write denied");
            }
        });
        assertThat(writing.login(server.endpoint("/mcp"))).isEqualTo("access-1");
        assertThat(notices.cacheReasons).containsExactly("write denied");

        notices.cacheReasons.clear();
        folder = TestFolders.directory(root, "invalidation");
        seed("old", "ended", 1L, server.origin() + "/token");
        AtomicInteger inspections = new AtomicInteger();
        Setup dropping = new Setup();
        dropping.protection = new FaultProtection(_ -> {
        }, name -> {
            // the read of the record inspects it once; the invalidation is the next to touch it
            if (name.startsWith("token-") && inspections.incrementAndGet() > 1) {
                throw new SecurityException("drop denied");
            }
        });
        server.routes.put("/token", request -> new String(request.body(), StandardCharsets.UTF_8).contains("grant_type=refresh_token")
                ? Reply.json(400, "{\"error\":\"invalid_grant\"}")
                : Reply.json(200, StubAuthorizationServer.token("access-new", "refresh-new", 3600)));

        assertThat(dropping.login(server.endpoint("/mcp"))).isEqualTo("access-new");
        assertThat(notices.cacheReasons).containsExactly("drop denied");
    }

    // TODO-CASE A folder that cannot be had is told with its path, and the sign-in goes on without a cache.
    @Test
    void aFolderThatCannotBeHadIsTold() throws IOException {
        Files.createDirectories(folder.getParent());
        Files.writeString(folder, "a file where the folder should be");

        assertThat(login()).isEqualTo("access-1");
        assertThat(login()).isEqualTo("access-2");

        assertThat(notices.cacheFolders).containsExactly(folder.toAbsolutePath(), folder.toAbsolutePath());
        assertThat(String.join("\n", notices.cacheReasons)).doesNotContain("access-").doesNotContain("refresh-");
    }
}
