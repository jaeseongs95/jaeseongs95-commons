// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import io.github.jaeseongs95.commons.oauth.EdDsaAccessTokens;

/** Verifies an access token signed with a key of the JDK, and refuses it for another audience. */
public final class Main {
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();

    private Main() {
    }

    public static void main(String[] args) throws GeneralSecurityException {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Instant now = Instant.parse("2027-01-01T00:00:00Z");
        String signed = encode("{\"alg\":\"EdDSA\",\"typ\":\"at+jwt\",\"kid\":\"k1\"}") + "."
                + encode("{\"iss\":\"issuer\",\"aud\":\"audience\",\"iat\":" + now.getEpochSecond() + ",\"exp\":" + (now.getEpochSecond() + 60) + "}");
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(pair.getPrivate());
        signature.update(signed.getBytes(StandardCharsets.US_ASCII));
        String token = signed + "." + BASE64.encodeToString(signature.sign());

        EdDsaAccessTokens tokens = new EdDsaAccessTokens("at+jwt", 32, 4096, Duration.ofSeconds(5));
        System.out.println("e2e.token.key=" + tokens.verify(token, "issuer", "audience", now, kid -> Optional.of(pair.getPublic()))
                .map(EdDsaAccessTokens.Verified::keyId).orElse("refused"));
        System.out.println("e2e.token.other=" + tokens.verify(token, "issuer", "other", now, kid -> Optional.of(pair.getPublic())).isPresent());
    }

    private static String encode(String json) {
        return BASE64.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
