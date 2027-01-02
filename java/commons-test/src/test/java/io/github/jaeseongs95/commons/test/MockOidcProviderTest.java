// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** The provider hands out a token that verifies with the key set it publishes, with the claims the test asks for. */
@Timeout(120)
@VeridgerKind("SEC")
class MockOidcProviderTest {
    // TODO-CASE The token verifies with the published key and carries the tweaked claims.
    @Test
    void theTokenVerifiesWithThePublishedKeyAndCarriesTheClaims() throws Exception {
        try (MockOidcProvider provider = MockOidcProvider.start("client", "subject", Duration.ofMinutes(10));
                TestHttp http = new TestHttp(Duration.ofSeconds(30))) {
            provider.issue("the-nonce", claims -> {
                claims.put("email", "a\"b@example.invalid");
                claims.remove("sub");
            });

            String discovery = http.send(TestHttp.Request.of("GET", URI.create(provider.issuer() + "/.well-known/openid-configuration"))).text();
            String keys = http.send(TestHttp.Request.of("GET", URI.create(provider.issuer() + "/jwks"))).text();
            String token = field(http.send(TestHttp.Request.of("POST", URI.create(provider.issuer() + "/token")).body("grant_type=x")).text(), "id_token");

            assertTrue(discovery.contains("\"jwks_uri\":\"" + provider.issuer() + "/jwks\""), discovery);
            String[] parts = token.split("\\.");
            String claims = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            assertTrue(claims.contains("\"nonce\":\"the-nonce\"") && claims.contains("\"aud\":\"client\"") && claims.contains("a\\\"b@example.invalid"), claims);
            assertFalse(claims.contains("\"sub\""), claims);
            assertTrue(verifies(key(keys), parts));
        }
    }

    private static String field(String json, String name) {
        Matcher found = Pattern.compile("\"" + name + "\":\"([^\"]*)\"").matcher(json);
        assertTrue(found.find(), json);
        return found.group(1);
    }

    private static PublicKey key(String keys) throws GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(new BigInteger(1, Base64.getUrlDecoder().decode(field(keys, "n"))),
                new BigInteger(1, Base64.getUrlDecoder().decode(field(keys, "e")))));
    }

    private static boolean verifies(PublicKey key, String[] parts) throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        return verifier.verify(Base64.getUrlDecoder().decode(parts[2]));
    }
}
