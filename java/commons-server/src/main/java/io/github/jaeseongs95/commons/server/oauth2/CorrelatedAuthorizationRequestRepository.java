// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.util.Assert;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import io.github.jaeseongs95.commons.base.Digests;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the authorization request of a sign-in in progress in the browser, in a short-lived {@code SameSite=Lax} cookie, so the cross-site callback of the provider finds its request although a
 * session cookie that is {@code SameSite=Strict} is not sent with it. No HTTP session is made or read, and the server keeps nothing per sign-in: any number of sign-ins may be started without
 * one pushing out another.
 *
 * <p>Every start of a sign-in gets a cookie of its own, named after its {@code state} ({@link #cookieName}), so the login tabs of one browser never share or overwrite a cookie. It is scoped to
 * the callback path, the one path that reads it. Where cookies are {@code Secure} the name starts with {@code __Secure-}, so a browser takes the cookie only from a secure origin
 * (RFC 6265bis, section 4.1.3.1); {@code __Host-} would need the path {@code /}. The value is what the callback reads of the request (with the PKCE verifier and the nonce; not the parameters
 * sent to the provider, nor the authorization URI built from them) and the end of its life after the start, as explicit JSON sealed with AES-256-GCM:
 * {@code base64url(version || nonce || ciphertext)} without padding. The additional authenticated data is the version and the name of the cookie, so a value opens only under the name it was
 * sealed for. The key is made at random when this instance is made and never leaves the process; a restart ends the sign-ins in progress. A value is opened only in the one text that this
 * repository writes: canonical base64url, the current version, an intact tag, the {@code state} of the callback and a time before its end.
 *
 * <p>The server does not remember which values were used: the callback deletes its cookie, the provider takes an authorization code once, and the code is bound to the PKCE verifier and the
 * nonce of this one request (RFC 9700, section 2.1), so a value sent again brings nothing without a fresh code of the same request.
 *
 * <p>The request taken by the callback stays readable for the rest of that request ({@link #taken}). The attributes of a request are text: a request that carries anything else is refused
 * when it is saved, rather than coming back changed.
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-client}, {@code tools.jackson.core:jackson-databind} and a servlet container, which this module does not bring.
 *
 * @see <a href="https://docs.spring.io/spring-security/reference/servlet/oauth2/client/authorization-grants.html">Spring Security: authorization grant support</a>
 */
@Slf4j
public final class CorrelatedAuthorizationRequestRepository implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    /**
     * What a product chooses.
     *
     * @param cookieName the start of the name of every cookie; the rest names the {@code state} of its sign-in
     * @param callbackPath the path of the callback within the context, starting with {@code /}; the cookie is scoped to it
     * @param lifetime how long a started sign-in may take; positive
     * @param secure whether cookies are {@code Secure} (they also are on a secure request)
     */
    public record Settings(String cookieName, String callbackPath, Duration lifetime, boolean secure) {
        /**
         * Checks the values.
         *
         * @throws IllegalArgumentException when {@code cookieName} is blank, {@code callbackPath} does not start with {@code /} or {@code lifetime} is not positive
         * @throws NullPointerException when a value is null
         */
        public Settings {
            if (cookieName.isBlank()) {
                throw new IllegalArgumentException("cookieName must not be blank.");
            }
            if (!callbackPath.startsWith("/")) {
                throw new IllegalArgumentException("callbackPath must start with /: " + callbackPath);
            }
            if (lifetime.isZero() || lifetime.isNegative()) {
                throw new IllegalArgumentException("lifetime must be positive: " + lifetime);
            }
        }
    }

    /** The prefix of the name of a correlation cookie that is {@code Secure}. */
    static final String SECURE_PREFIX = "__Secure-";
    /** The most a browser keeps of one cookie's name and value (RFC 6265, section 6.1). */
    static final int MAX_COOKIE_BYTES = 4096;
    /** The first byte of every sealed value. */
    static final byte VERSION = 1;
    private static final String TAKEN_ATTRIBUTE = CorrelatedAuthorizationRequestRepository.class.getName() + ".taken";
    /** The hex digits of {@code sha256(state)} that name the cookie of a sign-in (128 bits). */
    private static final int STATE_TAG_LENGTH = 32;
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int HEADER_BYTES = 1 + NONCE_BYTES;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final Settings settings;
    private final Clock clock;
    private final JsonMapper json;
    private final SecureRandom random;
    private final SecretKeySpec key;

    /**
     * Creates a repository with a fresh key.
     *
     * @param settings what the product chooses
     * @param clock stamps and judges the end of a sign-in
     * @param json writes and reads the sealed request
     * @param random makes the key and the nonces
     * @throws NullPointerException when an argument is null
     */
    public CorrelatedAuthorizationRequestRepository(Settings settings, Clock clock, JsonMapper json, SecureRandom random) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.json = Objects.requireNonNull(json, "json");
        this.random = Objects.requireNonNull(random, "random");
        byte[] secret = new byte[KEY_BYTES];
        random.nextBytes(secret);
        this.key = new SecretKeySpec(secret, "AES");
    }

    /**
     * The authorization request the callback of {@code request} took from such a repository.
     *
     * @param request the request of the callback
     * @return the taken request, or null when none was taken
     */
    public static @Nullable OAuth2AuthorizationRequest taken(HttpServletRequest request) {
        return request.getAttribute(TAKEN_ATTRIBUTE) instanceof OAuth2AuthorizationRequest taken ? taken : null;
    }

    /**
     * The name of the correlation cookie of the sign-in with {@code state}.
     *
     * @param state the state of the sign-in
     * @return the prefix (when cookies are Secure), the cookie name and 32 hex digits of the SHA-256 of the state
     * @throws NullPointerException when {@code state} is null
     */
    public String cookieName(String state) {
        return (settings.secure() ? SECURE_PREFIX : "") + settings.cookieName() + "_" + Digests.sha256Hex(state).substring(0, STATE_TAG_LENGTH);
    }

    @Override
    public @Nullable OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        String state = state(request);
        if (state == null) {
            return null;
        }
        return openFirst(cookieName(state), readCookies(request, state), state);
    }

    @Override
    public void saveAuthorizationRequest(@Nullable OAuth2AuthorizationRequest authorizationRequest, HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) {
            removeAuthorizationRequest(request, response);
            return;
        }
        // As the framework's own session repository requires: a request to remember has a state.
        String state = authorizationRequest.getState();
        Assert.hasText(state, "authorizationRequest.state cannot be empty");
        String name = cookieName(state);
        String value = seal(name, Sealed.of(authorizationRequest, state, clock.instant().plus(settings.lifetime())));
        if (name.length() + 1 + value.length() > MAX_COOKIE_BYTES) {
            throw new IllegalArgumentException("the authorization request does not fit into a cookie of " + MAX_COOKIE_BYTES + " bytes");
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, name, value, settings.lifetime()).toString());
    }

    @Override
    public @Nullable OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        String state = state(request);
        if (state == null) {
            return null;
        }
        List<String> values = readCookies(request, state);
        if (values.isEmpty()) {
            return null;
        }
        String name = cookieName(state);
        OAuth2AuthorizationRequest taken = openFirst(name, values, state);
        // The sign-in of this cookie is done: its cookie goes, the cookies of other login tabs stay.
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, name, "", Duration.ZERO).toString());
        if (taken != null) {
            request.setAttribute(TAKEN_ATTRIBUTE, taken);
        }
        return taken;
    }

    private ResponseCookie cookie(HttpServletRequest request, String name, String value, Duration maxAge) {
        String context = request.getContextPath();
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(settings.secure() || request.isSecure() || name.startsWith(SECURE_PREFIX))
                .sameSite("Lax")
                .path((context == null ? "" : context) + settings.callbackPath())
                .maxAge(maxAge)
                .build();
    }

    /** {@code base64url(version || nonce || AES-GCM(json))}, authenticated together with the version and {@code name}. */
    private String seal(String name, Sealed sealed) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        Cipher cipher = cipher(Cipher.ENCRYPT_MODE, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(associatedData(name));
        byte[] ciphertext;
        try {
            ciphertext = cipher.doFinal(json.writeValueAsBytes(sealed));
        } catch (GeneralSecurityException failed) {
            throw new IllegalStateException("AES-GCM failed to seal", failed);
        }
        byte[] out = new byte[HEADER_BYTES + ciphertext.length];
        out[0] = VERSION;
        System.arraycopy(nonce, 0, out, 1, NONCE_BYTES);
        System.arraycopy(ciphertext, 0, out, HEADER_BYTES, ciphertext.length);
        return ENCODER.encodeToString(out);
    }

    /**
     * The request of the first of {@code values} that opens. A browser sends every cookie of a name that fits the request, also one that was set for another path or domain, in an order this
     * application does not choose; a value that was not sealed here does not hide the one that was.
     */
    private @Nullable OAuth2AuthorizationRequest openFirst(String name, List<String> values, String state) {
        for (String value : values) {
            OAuth2AuthorizationRequest opened = open(name, value, state);
            if (opened != null) {
                return opened;
            }
        }
        return null;
    }

    /** The request sealed in {@code value} under {@code name} for {@code state} that has not ended; null for any other text. */
    private @Nullable OAuth2AuthorizationRequest open(String name, String value, String state) {
        if (value.length() > MAX_COOKIE_BYTES) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException notBase64) {
            LOG.debug("A correlation cookie that is no Base64 text is none of this repository's", notBase64);
            return null;
        }
        if (constantTimeDiffers(ENCODER.encodeToString(bytes), value) || bytes.length < HEADER_BYTES + TAG_BITS / Byte.SIZE || bytes[0] != VERSION) {
            return null;
        }
        byte[] plain = decrypt(name, bytes);
        if (plain == null) {
            return null;
        }
        Sealed sealed;
        try {
            sealed = json.readValue(plain, Sealed.class);
        } catch (JacksonException unreadable) {
            LOG.debug("A sealed authorization request that is not readable JSON", unreadable);
            return null;
        }
        // The tag held, so the JSON is one this repository wrote: complete() guards a key that wrote another layout.
        if (!sealed.complete() || constantTimeDiffers(state, sealed.state()) || !Instant.ofEpochMilli(sealed.expiresAt()).isAfter(clock.instant())) {
            return null;
        }
        return sealed.request();
    }

    private static boolean constantTimeDiffers(String expected, @Nullable String actual) {
        return actual == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private byte @Nullable [] decrypt(String name, byte[] bytes) {
        Cipher cipher = cipher(Cipher.DECRYPT_MODE, new GCMParameterSpec(TAG_BITS, bytes, 1, NONCE_BYTES));
        cipher.updateAAD(associatedData(name));
        try {
            return cipher.doFinal(bytes, HEADER_BYTES, bytes.length - HEADER_BYTES);
        } catch (AEADBadTagException forged) {
            LOG.debug("A correlation cookie whose tag does not hold", forged);
            return null;
        } catch (GeneralSecurityException failed) {
            throw new IllegalStateException("AES-GCM failed to open", failed);
        }
    }

    private Cipher cipher(int mode, GCMParameterSpec parameters) {
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(mode, key, parameters);
            return cipher;
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("AES-GCM is not available", unavailable);
        }
    }

    private static byte[] associatedData(String name) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        byte[] data = new byte[1 + nameBytes.length];
        data[0] = VERSION;
        System.arraycopy(nameBytes, 0, data, 1, nameBytes.length);
        return data;
    }

    private static @Nullable String state(HttpServletRequest request) {
        String state = request.getParameter(OAuth2ParameterNames.STATE);
        return state == null || state.isBlank() ? null : state;
    }

    /** The values of the cookies named after the sign-in with {@code state}, in the order the browser sent them. */
    private List<String> readCookies(HttpServletRequest request, String state) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return List.of();
        }
        byte[] expectedName = cookieName(state).getBytes(StandardCharsets.UTF_8);
        List<String> values = new ArrayList<>();
        for (Cookie cookie : cookies) {
            String name = cookie.getName();
            if (name != null && MessageDigest.isEqual(expectedName, name.getBytes(StandardCharsets.UTF_8)) && cookie.getValue() != null) {
                values.add(cookie.getValue());
            }
        }
        return values;
    }

    /**
     * What a cookie seals: every field of the request that the callback reads or compares, written explicitly under short names (no type information, no Java serialization), and the end of its
     * life in epoch milliseconds. The parameters sent to the provider are left out: the callback compares none of them, and the builder makes the authorization URI again without them. A field
     * is null only in a JSON that this repository did not write ({@link #complete}).
     */
    record Sealed(@JsonProperty("e") long expiresAt, @JsonProperty("u") @Nullable String authorizationUri,
            @JsonProperty("c") @Nullable String clientId, @JsonProperty("r") @Nullable String redirectUri,
            @JsonProperty("p") @Nullable List<String> scopes, @JsonProperty("s") @Nullable String state,
            @JsonProperty("a") @Nullable Map<String, String> attributes) {

        static Sealed of(OAuth2AuthorizationRequest request, String state, Instant expiresAt) {
            return new Sealed(expiresAt.toEpochMilli(), request.getAuthorizationUri(), request.getClientId(), request.getRedirectUri(),
                    List.copyOf(request.getScopes()), state, text(request.getAttributes()));
        }

        /** Whether every field the request needs came back (the JSON of a sealed value always has them all). */
        boolean complete() {
            return authorizationUri != null && clientId != null && scopes != null && state != null && attributes != null;
        }

        /** The request of a {@linkplain #complete complete} value. */
        OAuth2AuthorizationRequest request() {
            return OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri(Objects.requireNonNull(authorizationUri))
                    .clientId(Objects.requireNonNull(clientId))
                    .redirectUri(redirectUri)
                    .scopes(new LinkedHashSet<>(Objects.requireNonNull(scopes)))
                    .state(state)
                    .attributes(new LinkedHashMap<>(Objects.requireNonNull(attributes)))
                    .build();
        }

        /** The attributes as text; a value of another type is refused, since it would not come back as it was. */
        private static Map<String, String> text(Map<String, Object> values) {
            Map<String, String> text = new LinkedHashMap<>();
            values.forEach((name, value) -> {
                if (!(value instanceof String string)) {
                    throw new IllegalArgumentException("the attribute " + name + " of an authorization request is not text");
                }
                text.put(name, string);
            });
            return text;
        }
    }
}
