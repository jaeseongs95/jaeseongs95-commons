// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.KeyPair;
import java.security.Provider;
import java.security.Security;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Ed25519 on a Java runtime without a provider of it. The providers are taken out of the provider list of the test JVM and put back in their places, so no other test of the JVM
 * runs meanwhile.
 */
@VeridgerKind("UNIT")
@Isolated("takes the Ed25519 providers out of the security provider list of the JVM")
class Ed25519WithoutProviderTest {
    private static final byte[] HEADER = "{\"alg\":\"EdDSA\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] PAYLOAD = "{}".getBytes(StandardCharsets.UTF_8);
    private static final int MAX = 4096;

    // TODO-CASE Without an Ed25519 provider every operation says what the runtime lacks, and works again with it.
    @Test
    void withoutAProviderEveryOperationSaysWhatIsMissing() throws InvalidKeyException {
        KeyPair pair = Ed25519.generateKeyPair();
        String encoded = Ed25519.encodePrivateKey(pair.getPrivate());
        String token = Ed25519Jws.sign(HEADER, PAYLOAD, pair.getPrivate());
        Provider[] before = Security.getProviders();
        Provider[] ed25519 = Security.getProviders("Signature.Ed25519");
        assertNotEquals(0, ed25519.length, "this JVM has a provider of Ed25519");
        try {
            Arrays.stream(ed25519).forEach(provider -> Security.removeProvider(provider.getName()));
            assertNull(Security.getProviders("KeyPairGenerator.Ed25519"));

            assertEquals("This JDK has no Ed25519 key pair generator", assertThrows(IllegalStateException.class, Ed25519::generateKeyPair).getMessage());
            assertEquals("This JDK has no Ed25519 key factory", assertThrows(IllegalStateException.class, () -> Ed25519.privateKey(encoded)).getMessage());
            assertEquals("This JDK has no Ed25519 signature",
                    assertThrows(IllegalStateException.class, () -> Ed25519Jws.sign(HEADER, PAYLOAD, pair.getPrivate())).getMessage());
            assertEquals("This JDK has no Ed25519 signature",
                    assertThrows(IllegalStateException.class, () -> Ed25519Jws.verify(token, MAX, _ -> pair.getPublic())).getMessage());
        } finally {
            for (Provider provider : ed25519) {
                Security.insertProviderAt(provider, Arrays.asList(before).indexOf(provider) + 1);
            }
        }

        assertArrayEquals(before, Security.getProviders());
        assertEquals(pair.getPrivate(), Ed25519.privateKey(encoded));
        assertArrayEquals(PAYLOAD, Ed25519Jws.verify(token, MAX, _ -> pair.getPublic()).payloadBytes());
    }
}
