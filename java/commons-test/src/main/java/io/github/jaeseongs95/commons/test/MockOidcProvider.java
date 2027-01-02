// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

/**
 * An OpenID Connect provider inside the test JVM: a discovery document, a key set and a token endpoint on a loopback port. A sign-in so runs end to end, with the ID token
 * validation of the client and without a connection to a real provider. The test makes the ID token the token endpoint hands out; the provider has no login page (the "browser" of
 * a test goes straight to the callback). The token is signed RS256.
 */
public final class MockOidcProvider implements AutoCloseable {
    private static final String KEY_ID = "mock-key";

    private final HttpServer server;
    private final KeyPair pair;
    private final String clientId;
    private final String subject;
    private final Duration lifetime;
    private final String issuer;
    private final AtomicReference<String> idToken = new AtomicReference<>("");

    private MockOidcProvider(HttpServer server, KeyPair pair, String clientId, String subject, Duration lifetime) {
        this.server = server;
        this.pair = pair;
        this.clientId = clientId;
        this.subject = subject;
        this.lifetime = lifetime;
        this.issuer = "http://localhost:" + server.getAddress().getPort();
    }

    /**
     * Starts a provider on a free loopback port.
     *
     * @param clientId the audience of the tokens
     * @param subject the subject of the tokens
     * @param lifetime how long a token is valid from its issue
     * @return the started provider
     */
    public static MockOidcProvider start(String clientId, String subject, Duration lifetime) {
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(lifetime, "lifetime");
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            MockOidcProvider provider = new MockOidcProvider(server, generator.generateKeyPair(), clientId, subject, lifetime);
            provider.routes();
            server.start();
            return provider;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("every JDK has RSA", failure);
        }
    }

    /**
     * The issuer URL.
     *
     * @return {@code http://localhost:<port>}
     */
    public String issuer() {
        return issuer;
    }

    /**
     * Makes the ID token that the token endpoint hands out next: the claims of a good token ({@code iss}, {@code sub}, {@code aud}, {@code iat}, {@code exp}, {@code nonce}), changed by
     * {@code tweak}, which may add, replace or remove claims. Values are strings, numbers, booleans, lists or maps.
     *
     * @param nonce the nonce of the authorization request
     * @param tweak changes the claims
     */
    public void issue(String nonce, Consumer<Map<String, Object>> tweak) {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", issuer);
        claims.put("sub", subject);
        claims.put("aud", clientId);
        claims.put("iat", now);
        claims.put("exp", now + lifetime.toSeconds());
        claims.put("nonce", Objects.requireNonNull(nonce, "nonce"));
        tweak.accept(claims);
        idToken.set(sign(json(Map.of("alg", "RS256", "kid", KEY_ID)), json(claims)));
    }

    private String sign(String header, String claims) {
        String signed = base64url(header.getBytes(StandardCharsets.UTF_8)) + "." + base64url(claims.getBytes(StandardCharsets.UTF_8));
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(pair.getPrivate());
            signature.update(signed.getBytes(StandardCharsets.US_ASCII));
            return signed + "." + base64url(signature.sign());
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("the test token cannot be signed", failure);
        }
    }

    /**
     * The properties of a Spring Security client registration for this provider.
     *
     * @param registrationId the name of the registration
     * @param clientSecret the client secret
     * @param redirectUri the redirect URI, the external address of the application
     * @return property names and values
     */
    public Map<String, String> springRegistrationProperties(String registrationId, String clientSecret, String redirectUri) {
        String registration = "spring.security.oauth2.client.registration." + registrationId + ".";
        return Map.of(registration + "client-id", clientId, registration + "client-secret", clientSecret,
                registration + "authorization-grant-type", "authorization_code", registration + "scope", "openid,email",
                registration + "redirect-uri", redirectUri, registration + "client-name", "Mock provider",
                "spring.security.oauth2.client.provider." + registrationId + ".issuer-uri", issuer);
    }

    private void routes() {
        server.createContext("/.well-known/openid-configuration", exchange -> reply(exchange, json(discovery())));
        server.createContext("/jwks", exchange -> reply(exchange, json(keys())));
        server.createContext("/token", exchange -> {
            exchange.getRequestBody().readAllBytes();
            reply(exchange, json(Map.of("access_token", "access-token", "token_type", "Bearer", "expires_in", lifetime.toSeconds(), "id_token", idToken.get())));
        });
    }

    private Map<String, Object> discovery() {
        return Map.of("issuer", issuer, "authorization_endpoint", issuer + "/authorize", "token_endpoint", issuer + "/token", "jwks_uri", issuer + "/jwks",
                "response_types_supported", List.of("code"), "subject_types_supported", List.of("public"), "id_token_signing_alg_values_supported", List.of("RS256"));
    }

    private Map<String, Object> keys() {
        RSAPublicKey key = (RSAPublicKey) pair.getPublic();
        return Map.of("keys", List.of(Map.of("kty", "RSA", "kid", KEY_ID, "use", "sig", "alg", "RS256",
                "n", base64url(unsigned(key.getModulus())), "e", base64url(unsigned(key.getPublicExponent())))));
    }

    private static byte[] unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static String base64url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The JSON text of maps, lists, strings, numbers, booleans and null. */
    private static String json(Object value) {
        StringBuilder text = new StringBuilder();
        append(text, value);
        return text.toString();
    }

    private static void append(StringBuilder text, @Nullable Object value) {
        switch (value) {
            case null -> text.append("null");
            case String string -> appendString(text, string);
            case Number number -> text.append(number);
            case Boolean bool -> text.append(bool);
            case Map<?, ?> map -> {
                text.append('{');
                String separator = "";
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    text.append(separator);
                    appendString(text, String.valueOf(entry.getKey()));
                    text.append(':');
                    append(text, entry.getValue());
                    separator = ",";
                }
                text.append('}');
            }
            case List<?> list -> {
                text.append('[');
                String separator = "";
                for (Object element : list) {
                    text.append(separator);
                    append(text, element);
                    separator = ",";
                }
                text.append(']');
            }
            default -> throw new IllegalArgumentException("no JSON for " + value.getClass().getName());
        }
    }

    private static void appendString(StringBuilder text, String value) {
        text.append('"');
        value.chars().forEach(c -> {
            if (c == '"' || c == '\\') {
                text.append('\\').append((char) c);
            } else if (c < 0x20) {
                text.append(String.format("\\u%04x", c));
            } else {
                text.append((char) c);
            }
        });
        text.append('"');
    }

    private static void reply(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
