// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.function.Supplier;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.OAuth2RefreshTokenGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.RestClientRefreshTokenTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.jaeseongs95.commons.base.RandomText;
import io.github.jaeseongs95.commons.base.WebAddress;
import io.github.jaeseongs95.commons.http.BoundedDownloader;
import io.github.jaeseongs95.commons.http.Deadline;
import io.github.jaeseongs95.commons.http.DownloadException;
import io.github.jaeseongs95.commons.http.LoopbackCallbacks;
import io.github.jaeseongs95.commons.json.Json;
import tools.jackson.core.JacksonException;

/**
 * The access token of a command-line program for a protected resource: OAuth 2.1 Authorization Code with PKCE (RFC 7636) for a public client that receives the redirect on a loopback
 * address (RFC 8252). The metadata of the resource (RFC 9728) names the authorization server, whose metadata (RFC 8414) names the endpoints; the client registers itself
 * (RFC 7591). A cached credential is used again, refreshed when it ends, and otherwise the person signs in with a browser.
 *
 * <p>Every address of the metadata and every address that a request goes to, redirects included, must pass the address rule, must have no user information and no fragment, and
 * must be {@code https} when the resource is not on this machine. The class serves no socket: the caller serves the redirect address and hands each request to the
 * {@link LoopbackCallbacks}.
 *
 * @param <C> what a sign-in brings for the wording of the answers to the browser
 */
public final class PkceLogin<C> {

    private static final int STATE_BYTES = 32;
    private static final int NOT_FOUND = 404;
    private static final String OFFLINE_ACCESS = "offline_access";

    /**
     * How the program presents itself.
     *
     * @param registrationId the name of the registration inside the program
     * @param clientName the name that is registered at the server and shown to the person
     */
    public record Client(String registrationId, String clientName) {
        /** Refuses blank names. */
        public Client {
            if (registrationId.isBlank() || clientName.isBlank()) {
                throw new IllegalArgumentException("the names of the client must not be blank");
            }
        }
    }

    /**
     * The limits of a sign-in.
     *
     * @param requestTime how long one request may take, the whole body of its answer and the redirects that lead to it included
     * @param loginTime how long the redirect of the browser is waited for
     * @param refreshMargin how long before its end a cached access token is no longer used
     * @param maxResponseBytes the most that is read of a metadata document or of the answer to a registration
     * @param maxRedirects the redirects that are followed to reach a metadata document
     */
    public record Limits(Duration requestTime, Duration loginTime, Duration refreshMargin, int maxResponseBytes, int maxRedirects) {
        /** Refuses values that no sign-in can work with. */
        public Limits {
            if (requestTime.isNegative() || requestTime.isZero() || loginTime.isNegative() || loginTime.isZero() || refreshMargin.isNegative()) {
                throw new IllegalArgumentException("requestTime and loginTime must be positive and refreshMargin not negative");
            }
            if (maxResponseBytes < 1 || maxResponseBytes == Integer.MAX_VALUE || maxRedirects < 0) {
                throw new IllegalArgumentException("maxResponseBytes must be positive and maxRedirects not negative");
            }
        }
    }

    /** Opens the browser of the person, where there is one; the address is also given to {@link Notices#authorize}. */
    @FunctionalInterface
    public interface Browser {
        /**
         * Opens the address.
         *
         * @param address the authorization request
         * @throws IOException when the sign-in cannot go on
         */
        void open(URI address) throws IOException;
    }

    /** Where the authorization server redirects to. */
    @FunctionalInterface
    public interface RedirectAddress {
        /**
         * The address, asked when a person has to sign in.
         *
         * @return the redirect address of the program
         * @throws IOException when the program cannot serve one
         */
        String redirectUri() throws IOException;
    }

    /** What a warning is about. */
    public enum Problem {
        /** The metadata cannot be used. */
        METADATA,
        /** A refresh was refused for a reason other than an ended grant. */
        REFRESH,
        /** The waiting thread was interrupted. */
        INTERRUPTED,
        /** The sign-in or a token request failed. */
        FAILED
    }

    /** What one sign-in tells the person. No text carries a token or the text of an exception of a request. */
    public interface Notices {
        /**
         * The address that the person signs in at.
         *
         * @param address the authorization request
         */
        void authorize(String address);

        /**
         * Why the sign-in failed, before {@link OAuthLoginException} is thrown.
         *
         * @param problem what failed
         * @param causes the simple class names of the exception and its causes, joined with {@code <-}
         */
        void warn(Problem problem, String causes);

        /**
         * The cache cannot be used: the sign-in goes on and nothing is stored.
         *
         * @param directory the folder of the cache
         * @param reason the message of the failure, or its class name when it has none
         */
        void cacheUnavailable(Path directory, String reason);
    }

    private final Client client;
    private final Limits limits;
    private final TokenCache cache;
    private final Predicate<URI> addressRule;
    private final LoopbackCallbacks<C> callbacks;
    private final RedirectAddress redirectAddress;
    private final Browser browser;
    private final Supplier<HttpClient> connections;
    private final Clock clock;
    private final SecureRandom random;

    /**
     * A sign-in of a program.
     *
     * @param client how the program presents itself
     * @param limits the times and sizes
     * @param cache where credentials are kept
     * @param addressRule which addresses may be asked and opened, such as {@link WebAddress#isAllowed}
     * @param callbacks the sign-ins that wait for a redirect
     * @param redirectAddress where the server redirects to
     * @param browser opens the authorization request
     * @param connections the client of the connections of the caller, which must follow no redirect; asked for every request
     * @param clock tells whether a token still lasts
     * @param random the source of the {@code state}
     */
    public PkceLogin(Client client, Limits limits, TokenCache cache, Predicate<URI> addressRule, LoopbackCallbacks<C> callbacks, RedirectAddress redirectAddress,
            Browser browser, Supplier<HttpClient> connections, Clock clock, SecureRandom random) {
        this.client = Objects.requireNonNull(client, "client");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.addressRule = Objects.requireNonNull(addressRule, "addressRule");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.redirectAddress = Objects.requireNonNull(redirectAddress, "redirectAddress");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * Returns an access token for a resource: the cached one while it lasts, a refreshed one, or that of a new sign-in in the browser. When the private storage of the cache
     * cannot be used, nothing is stored anywhere else and the sign-in goes on without a cache.
     *
     * @param resource the protected resource
     * @param answerContext what the answers to the browser are worded from
     * @param notices what is told to the person
     * @return the access token
     * @throws OAuthLoginException when there is none
     */
    public String login(URI resource, C answerContext, Notices notices) {
        Objects.requireNonNull(answerContext, "answerContext");
        Objects.requireNonNull(notices, "notices");
        try {
            String requestedResource = normalize(resource.toASCIIString(), false);
            boolean requireHttps = WebAddress.isRemote(URI.create(requestedResource));
            ResourceMetadata protectedResource;
            AuthorizationMetadata authorization;
            String normalizedResource;
            String issuer;
            try {
                protectedResource = readResourceMetadata(resource, requireHttps);
                authorization = readAuthorizationMetadata(resource, protectedResource, requireHttps);
                normalizedResource = normalize(protectedResource.resource(), requireHttps);
                if (!sameOrigin(requestedResource, normalizedResource)) {
                    throw metadataFailed();
                }
                String declaredIssuer = normalize(protectedResource.authorizationServers().getFirst(), requireHttps);
                String named = authorization.issuer();
                issuer = normalize(named == null ? declaredIssuer : named, requireHttps);
                if (named != null && protectedResource.authorizationServers().stream().map(entry -> normalize(entry, requireHttps)).noneMatch(issuer::equals)) {
                    throw metadataFailed();
                }
            } catch (IOException | JacksonException | IllegalArgumentException unusable) {
                notices.warn(Problem.METADATA, causes(unusable));
                throw metadataFailed();
            }
            String tokenEndpoint = authorization.tokenEndpoint();

            try (CacheSession session = new CacheSession(notices, requestedResource, normalizedResource, issuer)) {
                Optional<TokenCache.Entry> cached = session.read();
                if (cached.isPresent()) {
                    TokenCache.Entry entry = cached.get();
                    boolean sameEndpoint = sameEndpoint(entry.tokenEndpoint(), tokenEndpoint);
                    if (sameEndpoint && lasts(entry)) {
                        return entry.accessToken();
                    }
                    String refreshToken = entry.refreshToken();
                    if (sameEndpoint && refreshToken != null && !refreshToken.isBlank()) {
                        try {
                            TokenCache.Entry refreshed = refresh(entry, protectedResource.resource(), issuer, authorization, refreshToken);
                            session.write(refreshed);
                            return refreshed.accessToken();
                        } catch (OAuth2AuthorizationException rejected) {
                            if (!"invalid_grant".equals(rejected.getError().getErrorCode())) {
                                notices.warn(Problem.REFRESH, causes(rejected));
                                throw failed();
                            }
                            session.invalidate();
                        }
                    }
                }
                TokenCache.Entry entry = browserLogin(answerContext, notices, protectedResource, authorization,
                        new Names(requestedResource, normalizedResource, issuer), requireHttps);
                session.write(entry);
                return entry.accessToken();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            notices.warn(Problem.INTERRUPTED, causes(interrupted));
            throw failed();
        } catch (IOException | ExecutionException | TimeoutException | OAuth2AuthorizationException | RestClientException | JacksonException
                | IllegalArgumentException | SecurityException | UnsupportedOperationException failure) {
            notices.warn(Problem.FAILED, causes(failure));
            throw failed();
        }
    }

    private record Names(String requestedResource, String resource, String issuer) {
    }

    /** The cache for one sign-in. When it cannot be used it says so once and then acts as an empty cache that keeps nothing. */
    private final class CacheSession implements AutoCloseable {

        private final Notices notices;
        private TokenCache.@Nullable Locked locked;

        CacheSession(Notices notices, String requestedResource, String resource, String issuer) {
            this.notices = notices;
            try {
                locked = cache.lock(requestedResource, resource, issuer);
            } catch (IOException | SecurityException | UnsupportedOperationException unusable) {
                unavailable(unusable);
            }
        }

        Optional<TokenCache.Entry> read() {
            if (locked == null) {
                return Optional.empty();
            }
            try {
                return locked.read();
            } catch (IOException | SecurityException | UnsupportedOperationException unusable) {
                unavailable(unusable);
                return Optional.empty();
            }
        }

        void write(TokenCache.Entry entry) {
            if (locked == null) {
                return;
            }
            try {
                locked.write(entry);
            } catch (IOException | SecurityException | UnsupportedOperationException unusable) {
                unavailable(unusable);
            }
        }

        void invalidate() {
            if (locked == null) {
                return;
            }
            try {
                locked.invalidate();
            } catch (IOException | SecurityException | UnsupportedOperationException unusable) {
                unavailable(unusable);
            }
        }

        private void unavailable(Exception failure) {
            IOException unlockFailure = release();
            if (unlockFailure != null) {
                failure.addSuppressed(unlockFailure);
            }
            tell(failure);
        }

        @Override
        public void close() {
            IOException unlockFailure = release();
            if (unlockFailure != null) {
                tell(unlockFailure);
            }
        }

        private void tell(Exception failure) {
            String message = failure.getMessage();
            notices.cacheUnavailable(cache.directory(), message == null ? failure.getClass().getSimpleName() : message);
        }

        /** Releases the lock; the failure to do so, if any, is for the caller to tell. */
        private @Nullable IOException release() {
            TokenCache.Locked held = locked;
            locked = null;
            if (held == null) {
                return null;
            }
            try {
                held.close();
                return null;
            } catch (IOException unlockFailure) {
                return unlockFailure;
            }
        }
    }

    private TokenCache.Entry browserLogin(C answerContext, Notices notices, ResourceMetadata protectedResource, AuthorizationMetadata authorization, Names names,
            boolean requireHttps) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String redirectUri = redirectAddress.redirectUri();
        String clientId = register(authorization.registrationEndpoint(), redirectUri);
        String state = RandomText.base64Url(random, STATE_BYTES);
        try (LoopbackCallbacks.SignIn<C> signIn = callbacks.open(state, answerContext)) {
            OAuth2AuthorizationRequest.Builder builder = OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri(authorization.authorizationEndpoint())
                    .clientId(clientId)
                    .redirectUri(redirectUri)
                    .state(state)
                    .additionalParameters(parameters -> parameters.put("resource", protectedResource.resource()));
            List<String> scopes = authorization.scopesSupported();
            if (scopes != null && scopes.contains(OFFLINE_ACCESS)) {
                builder.scopes(Set.of(OFFLINE_ACCESS));
            }
            OAuth2AuthorizationRequestCustomizers.withPkce().accept(builder);
            OAuth2AuthorizationRequest request = builder.build();
            String address = request.getAuthorizationRequestUri();
            URI browserAddress = URI.create(address);
            // checked once more before it is opened: a file, a share or a script is never handed to the browser
            if (!allowed(browserAddress, requireHttps)) {
                throw metadataFailed();
            }
            notices.authorize(address);
            browser.open(browserAddress);

            LoopbackCallbacks.Callback result = signIn.await(limits.loginTime());
            String code = result.code();
            if (!result.succeeded() || code == null) {
                throw failed();
            }
            OAuth2AuthorizationResponse response = OAuth2AuthorizationResponse.success(code).redirectUri(redirectUri).state(state).build();
            OAuth2AuthorizationCodeGrantRequest grant = new OAuth2AuthorizationCodeGrantRequest(
                    registration(clientId, redirectUri, authorization), new OAuth2AuthorizationExchange(request, response));
            RestClientAuthorizationCodeTokenResponseClient tokens = new RestClientAuthorizationCodeTokenResponseClient();
            tokens.setRestClient(tokenClient());
            tokens.addParametersConverter(ignored -> resourceParameter(protectedResource.resource()));
            return entry(names, clientId, redirectUri, authorization.tokenEndpoint(), tokens.getTokenResponse(grant), null);
        }
    }

    private TokenCache.Entry refresh(TokenCache.Entry cached, String resource, String issuer, AuthorizationMetadata authorization, String refreshToken) {
        Long expiry = cached.expiresAtEpochMillis();
        OAuth2AccessToken previous = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, cached.accessToken(), null,
                expiry == null ? null : Instant.ofEpochMilli(expiry), Set.of());
        OAuth2RefreshTokenGrantRequest grant = new OAuth2RefreshTokenGrantRequest(registration(cached.clientId(), cached.redirectUri(), authorization), previous,
                new OAuth2RefreshToken(refreshToken, null));
        RestClientRefreshTokenTokenResponseClient tokens = new RestClientRefreshTokenTokenResponseClient();
        tokens.setRestClient(tokenClient());
        tokens.addParametersConverter(ignored -> resourceParameter(resource));
        return entry(new Names(cached.requestedResource(), cached.resource(), issuer), cached.clientId(), cached.redirectUri(), authorization.tokenEndpoint(),
                tokens.getTokenResponse(grant), refreshToken);
    }

    private static TokenCache.Entry entry(Names names, String clientId, String redirectUri, String tokenEndpoint, OAuth2AccessTokenResponse response,
            @Nullable String previousRefreshToken) {
        OAuth2AccessToken access = response.getAccessToken();
        if (access.getTokenValue().isBlank()) {
            throw failed();
        }
        OAuth2RefreshToken refresh = response.getRefreshToken();
        Instant expiresAt = access.getExpiresAt();
        return new TokenCache.Entry(names.requestedResource(), names.resource(), names.issuer(), clientId, redirectUri, tokenEndpoint, access.getTokenValue(),
                refresh == null ? previousRefreshToken : refresh.getTokenValue(), expiresAt == null ? null : expiresAt.toEpochMilli());
    }

    private ClientRegistration registration(String clientId, String redirectUri, AuthorizationMetadata authorization) {
        return ClientRegistration.withRegistrationId(client.registrationId())
                .clientId(clientId)
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(redirectUri)
                .authorizationUri(authorization.authorizationEndpoint())
                .tokenUri(authorization.tokenEndpoint())
                .clientName(client.clientName())
                .build();
    }

    /** The client of a token request: the form of the request, the token response and the errors of OAuth. */
    private RestClient tokenClient() {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(connections.get());
        requests.setReadTimeout(limits.requestTime());
        return RestClient.builder()
                .configureMessageConverters(converters -> converters.disableDefaults()
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .requestFactory(requests)
                .build();
    }

    private static LinkedMultiValueMap<String, String> resourceParameter(String resource) {
        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("resource", resource);
        return parameters;
    }

    private boolean lasts(TokenCache.Entry entry) {
        Long expiresAt = entry.expiresAtEpochMillis();
        try {
            return expiresAt != null && Instant.ofEpochMilli(expiresAt).isAfter(clock.instant().plus(limits.refreshMargin()));
        } catch (DateTimeException invalid) {
            return false;
        }
    }

    private boolean sameEndpoint(String left, String right) {
        try {
            Optional<String> normal = normalForm(left, false);
            return normal.isPresent() && normal.equals(normalForm(right, false));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean sameOrigin(String left, String right) {
        URI leftUri = URI.create(left);
        URI rightUri = URI.create(right);
        return Objects.equals(leftUri.getScheme(), rightUri.getScheme()) && Objects.equals(leftUri.getRawAuthority(), rightUri.getRawAuthority());
    }

    private ResourceMetadata readResourceMetadata(URI resource, boolean requireHttps) throws IOException, InterruptedException {
        String name = "oauth-protected-resource";
        ResourceDocument document = firstDocument(List.of(wellKnown(name, resource), wellKnown(name, origin(resource))), ResourceDocument.class,
                ResourceDocument::namesAServer, requireHttps);
        String described = document.resource();
        List<@Nullable String> servers = document.authorizationServers();
        if (described == null || servers == null) {
            throw metadataFailed();
        }
        return new ResourceMetadata(described, servers);
    }

    /** The metadata of the first server that the resource names: at the address of the server itself, else beside the resource. */
    private AuthorizationMetadata readAuthorizationMetadata(URI resource, ResourceMetadata protectedResource, boolean requireHttps)
            throws IOException, InterruptedException {
        String name = "oauth-authorization-server";
        // a slash at the end of an issuer is no part of the address of its metadata (RFC 8414, 3.1)
        URI issuer = URI.create(StringUtils.trimTrailingCharacter(normalize(protectedResource.authorizationServers().getFirst(), requireHttps), '/'));
        AuthorizationDocument document = firstDocument(List.of(wellKnown(name, issuer), wellKnown(name, origin(resource)), wellKnown(name, origin(issuer))),
                AuthorizationDocument.class, AuthorizationDocument::isComplete, requireHttps);
        return new AuthorizationMetadata(document.issuer(), normalize(document.authorizationEndpoint(), requireHttps),
                normalize(document.tokenEndpoint(), requireHttps), normalize(document.registrationEndpoint(), requireHttps), document.scopesSupported());
    }

    /** The address of a metadata document: its name stands between the host and the path of what it describes (RFC 8414, RFC 9728). */
    private static URI wellKnown(String name, URI described) {
        String path = Objects.requireNonNullElse(described.getRawPath(), "");
        return origin(described).resolve("/.well-known/" + name + ("/".equals(path) ? "" : path));
    }

    /** The first document at these addresses that is there and usable; without one the metadata has failed. */
    private <T> T firstDocument(List<URI> addresses, Class<T> type, Predicate<T> usable, boolean requireHttps) throws IOException, InterruptedException {
        for (URI address : new LinkedHashSet<>(addresses)) {
            Optional<T> document = getJson(address, type, requireHttps).filter(usable);
            if (document.isPresent()) {
                return document.get();
            }
        }
        throw metadataFailed();
    }

    /**
     * Reads a JSON document; only an answer with status 200 is one. The redirects and the body share the time of one request. There is nothing only where the server says so
     * (404); any other refusal is a failure, and so is the JSON text {@code null}.
     */
    private <T> Optional<T> getJson(URI uri, Class<T> type, boolean requireHttps) throws IOException, InterruptedException {
        URI first = URI.create(normalize(uri.toASCIIString(), requireHttps));
        BoundedDownloader.Policy policy = new BoundedDownloader.Policy(
                target -> allowed(target, requireHttps) ? Optional.empty() : Optional.of(DownloadException.Reason.INVALID_URL), limits.maxRedirects(),
                limits.requestTime(), limits.requestTime(), Map.of("Accept", "application/json"));
        byte[] body;
        try {
            body = new BoundedDownloader(connections.get(), policy).bytes(first, limits.maxResponseBytes());
        } catch (DownloadException failure) {
            if (failure.reason() == DownloadException.Reason.HTTP_STATUS && failure.status() == NOT_FOUND) {
                return Optional.empty();
            }
            if (failure.reason() == DownloadException.Reason.INTERRUPTED) {
                InterruptedException interrupted = new InterruptedException();
                interrupted.initCause(failure);
                throw interrupted;
            }
            throw failure;
        }
        return Optional.of(metadata(Json.MAPPER.readerFor(type).readValue(body)));
    }

    /** The JSON text null is read as no document at all, which is metadata that cannot be used. */
    private static <T> T metadata(@Nullable T document) {
        if (document == null) {
            throw metadataFailed();
        }
        return document;
    }

    /** Registers the program as a client and returns the client id that the server gave it. */
    private String register(String endpoint, String redirectUri) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_name", client.clientName());
        body.put("redirect_uris", List.of(redirectUri));
        body.put("grant_types", List.of(AuthorizationGrantType.AUTHORIZATION_CODE.getValue(), AuthorizationGrantType.REFRESH_TOKEN.getValue()));
        body.put("response_types", List.of("code"));
        body.put("token_endpoint_auth_method", ClientAuthenticationMethod.NONE.getValue());
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(limits.requestTime())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.MAPPER.writeValueAsString(body))).build();
        Deadline deadline = Deadline.after(limits.requestTime());
        HttpResponse<InputStream> response = connections.get().send(request, HttpResponse.BodyHandlers.ofInputStream());
        String clientId;
        try (InputStream answer = deadline.guard(response.body())) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw failed();
            }
            byte[] bytes = answer.readNBytes(limits.maxResponseBytes() + 1);
            if (bytes.length > limits.maxResponseBytes()) {
                throw new IOException("the body is longer than " + limits.maxResponseBytes() + " bytes");
            }
            clientId = clientIdOf(Json.MAPPER.readerFor(RegistrationDocument.class).readValue(bytes));
        }
        if (clientId == null || clientId.isBlank()) {
            throw failed();
        }
        return clientId;
    }

    /** The JSON text null is a well-formed answer without a registration. */
    private static @Nullable String clientIdOf(@Nullable RegistrationDocument registration) {
        return registration == null ? null : registration.clientId();
    }

    private boolean allowed(URI uri, boolean requireHttps) {
        return addressRule.test(uri) && uri.getRawFragment() == null && uri.getRawUserInfo() == null
                && (!requireHttps || "https".equalsIgnoreCase(uri.getScheme()));
    }

    private static URI origin(URI uri) {
        return URI.create(uri.getScheme() + "://" + uri.getRawAuthority());
    }

    /** The address in its normal form; a sign-in whose address is not allowed cannot use the metadata of the server. */
    private String normalize(@Nullable String value, boolean requireHttps) {
        if (value == null) {
            throw metadataFailed();
        }
        return normalForm(value, requireHttps).orElseThrow(PkceLogin::metadataFailed);
    }

    /**
     * The address with a lower-case scheme and host, without dot segments and the default port of its scheme, or nothing when it is not absolute, has no host or is not allowed.
     *
     * @throws IllegalArgumentException when the text is no URI
     */
    private Optional<String> normalForm(String value, boolean requireHttps) {
        URI uri = URI.create(value).normalize();
        if (!uri.isAbsolute() || uri.getHost() == null || !allowed(uri, requireHttps)) {
            return Optional.empty();
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        int port = uri.getPort();
        if ("http".equals(scheme) && port == 80 || "https".equals(scheme) && port == 443) {
            port = -1;
        }
        StringBuilder normal = new StringBuilder(scheme).append("://").append(host);
        if (port >= 0) {
            normal.append(':').append(port);
        }
        String path = uri.getRawPath();
        if (path != null) {
            normal.append(path);
        }
        if (uri.getRawQuery() != null) {
            normal.append('?').append(uri.getRawQuery());
        }
        return Optional.of(URI.create(normal.toString()).toASCIIString());
    }

    private static String causes(Throwable failure) {
        List<String> chain = new ArrayList<>();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            chain.add(current.getClass().getSimpleName());
        }
        return String.join(" <- ", chain);
    }

    private static OAuthLoginException failed() {
        return new OAuthLoginException(OAuthLoginException.Kind.FAILED);
    }

    private static OAuthLoginException metadataFailed() {
        return new OAuthLoginException(OAuthLoginException.Kind.METADATA_FAILED);
    }

    /** The metadata of the protected resource as the server wrote it: any member can be missing. */
    private record ResourceDocument(@JsonProperty("resource") @Nullable String resource,
            @JsonProperty("authorization_servers") @Nullable List<@Nullable String> authorizationServers) {

        boolean namesAServer() {
            return authorizationServers != null && !authorizationServers.isEmpty();
        }
    }

    private record ResourceMetadata(String resource, List<@Nullable String> authorizationServers) {
    }

    /** The metadata of the authorization server as the server wrote it: any member can be missing. */
    private record AuthorizationDocument(@JsonProperty("issuer") @Nullable String issuer,
            @JsonProperty("authorization_endpoint") @Nullable String authorizationEndpoint,
            @JsonProperty("token_endpoint") @Nullable String tokenEndpoint,
            @JsonProperty("registration_endpoint") @Nullable String registrationEndpoint,
            @JsonProperty("scopes_supported") @Nullable List<String> scopesSupported) {

        boolean isComplete() {
            return authorizationEndpoint != null && tokenEndpoint != null && registrationEndpoint != null;
        }
    }

    private record AuthorizationMetadata(@Nullable String issuer, String authorizationEndpoint, String tokenEndpoint, String registrationEndpoint,
            @Nullable List<String> scopesSupported) {
    }

    private record RegistrationDocument(@JsonProperty("client_id") @Nullable String clientId) {
    }
}
