// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The signing fixtures sign what their specifications define, checked with the JDK alone. */
@VeridgerKind("SEC")
class SigningFixturesTest {
    // TODO-CASE The assertion of the software passkey verifies with its COSE key over the authenticator data and client data hash, and not over other data.
    @Test
    void aPasskeyAssertionVerifiesWithItsPublicKey() throws GeneralSecurityException {
        SoftwarePasskey passkey = new SoftwarePasskey();
        SoftwarePasskey.Assertion assertion = passkey.assertion("challenge", "example.invalid", "https://example.invalid");
        byte[] cose = Base64.getUrlDecoder().decode(passkey.publicKey());
        PublicKey key = p256(Arrays.copyOfRange(cose, 10, 42), Arrays.copyOfRange(cose, 45, 77));
        byte[] data = Base64.getUrlDecoder().decode(assertion.authenticatorData());
        byte[] client = Base64.getUrlDecoder().decode(assertion.clientDataJson());

        assertTrue(verifies(key, assertion, data, MessageDigest.getInstance("SHA-256").digest(client)));
        assertFalse(verifies(key, assertion, data, MessageDigest.getInstance("SHA-256").digest(data)));
    }

    // TODO-CASE An SSH signature verifies over the signed data of its namespace and not over that of another namespace.
    @Test
    void anSshSignatureBelongsToItsNamespace() throws GeneralSecurityException, IOException {
        KeyPair key = TestSshSignatures.newKey();
        byte[] message = "message".getBytes(StandardCharsets.UTF_8);
        byte[] raw = TestSshSignatures.rawSignature(key, "one", "sha512", message);

        assertTrue(verifies(key, signedData("one", message), raw));
        assertFalse(verifies(key, signedData("two", message), raw));
        String file = new String(TestSshSignatures.sign(key, "one", message), StandardCharsets.US_ASCII);
        assertTrue(file.startsWith("-----BEGIN SSH SIGNATURE-----\n") && file.endsWith("-----END SSH SIGNATURE-----\n"), file);
    }

    private static PublicKey p256(byte[] x, byte[] y) throws GeneralSecurityException {
        AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        ECPoint point = new ECPoint(new BigInteger(1, x), new BigInteger(1, y));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, parameters.getParameterSpec(ECParameterSpec.class)));
    }

    private static boolean verifies(PublicKey key, SoftwarePasskey.Assertion assertion, byte[] data, byte[] hash) throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(key);
        verifier.update(data);
        verifier.update(hash);
        return verifier.verify(Base64.getUrlDecoder().decode(assertion.signature()));
    }

    private static boolean verifies(KeyPair key, byte[] data, byte[] signature) throws GeneralSecurityException {
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(key.getPublic());
        verifier.update(data);
        return verifier.verify(signature);
    }

    private static byte[] signedData(String namespace, byte[] message) throws GeneralSecurityException, IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write("SSHSIG".getBytes(StandardCharsets.US_ASCII));
        for (byte[] field : new byte[][] {namespace.getBytes(StandardCharsets.UTF_8), new byte[0], "sha512".getBytes(StandardCharsets.US_ASCII),
                MessageDigest.getInstance("SHA-512").digest(message)}) {
            out.writeInt(field.length);
            out.write(field);
        }
        return bytes.toByteArray();
    }
}
