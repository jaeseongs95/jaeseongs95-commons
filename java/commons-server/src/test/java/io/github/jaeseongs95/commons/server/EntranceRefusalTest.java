// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;

import jakarta.servlet.ServletException;

import io.github.jaeseongs95.commons.http.Deadline;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the entrance does with a request it must not take: a body over the limit, a body that stops arriving, a token that proves nothing. */
@VeridgerKind("SEC")
class EntranceRefusalTest {
    private static final int LIMIT = 8;

    @Test
    @Timeout(60)
    @VeridgerCase("CF-TC-SEC-0002")
    void anOversizedOrStalledBodyAndAnUnsignedTokenAreRefused() throws IOException, ServletException, JOSEException {
        List<BodyGuardFilter.Reason> refused = new ArrayList<>();
        BodyGuardFilter filter = BodyGuardFilter.of(BodyGuardFilter.Settings.json(LIMIT), (_, _, _, reason, _) -> refused.add(reason));
        for (boolean chunked : new boolean[] {false, true}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api") {
                @Override
                public long getContentLengthLong() {
                    return chunked ? -1 : super.getContentLengthLong();
                }
            };
            request.setContentType("application/json");
            request.setContent(new byte[LIMIT + 1]);
            if (chunked) {
                request.addHeader("Transfer-Encoding", "chunked");
            }
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, response, chain);

            assertNull(chain.getRequest(), "the request goes no further, chunked: " + chunked);
            assertEquals("close", response.getHeader("Connection"));
        }
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE, BodyGuardFilter.Reason.BODY_TOO_LARGE), refused);

        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                Socket client = new Socket(listener.getInetAddress(), listener.getLocalPort());
                Socket sender = listener.accept();
                InputStream body = Deadline.after(Duration.ofMillis(200)).guard(client.getInputStream())) {
            sender.getOutputStream().write('[');
            sender.getOutputStream().flush();
            assertThrows(HttpTimeoutException.class, body::readAllBytes);
        }

        String server = "https://server.example.test";
        JwtDecoder decoder = AccessTokens.decoder(
                new ImmutableJWKSet<>(new JWKSet(new ECKeyGenerator(Curve.P_256).keyID("k").generate().toPublicJWK())),
                SignatureAlgorithm.ES256,
                JwtTypeValidator.jwt(),
                server,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        String unsigned = new PlainJWT(new JWTClaimsSet.Builder().issuer(server).audience(server).subject("p1").build()).serialize();
        assertThrows(BadJwtException.class, () -> decoder.decode(unsigned));
    }
}
