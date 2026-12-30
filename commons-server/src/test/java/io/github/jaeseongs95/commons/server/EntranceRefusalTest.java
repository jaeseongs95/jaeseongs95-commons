// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;

import jakarta.servlet.ServletException;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** What the entrance does with a request it must not take: a body over the limit, a body that stops arriving, a token that proves nothing. */
@VeridgerKind("SEC")
class EntranceRefusalTest {
    private static final int LIMIT = 8;

    @Test
    @Timeout(60)
    @VeridgerCase("CF-TC-SEC-0002")
    void anOversizedOrStalledBodyAndAnUnsignedTokenAreRefused() throws IOException, ServletException, JOSEException {
        List<BodyGuardFilter.Reason> refused = new ArrayList<>();
        BodyGuardFilter filter = new BodyGuardFilter(LIMIT, Set.of(), (_, _, _, reason) -> refused.add(reason));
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
                InputStream body = client.getInputStream();
                BodyDeadline deadline = new BodyDeadline(body, Duration.ofMillis(200))) {
            sender.getOutputStream().write('[');
            sender.getOutputStream().flush();
            assertThrows(IOException.class, body::readAllBytes);
            assertTrue(deadline.passed());
        }

        String server = "https://server.example.test";
        JwtDecoder decoder = AccessTokens.decoder(
                new ImmutableJWKSet<>(new JWKSet(new ECKeyGenerator(Curve.P_256).keyID("k").generate().toPublicJWK())),
                SignatureAlgorithm.ES256,
                server,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        String unsigned = new PlainJWT(new JWTClaimsSet.Builder().issuer(server).audience(server).subject("p1").build()).serialize();
        assertThrows(BadJwtException.class, () -> decoder.decode(unsigned));
    }
}
