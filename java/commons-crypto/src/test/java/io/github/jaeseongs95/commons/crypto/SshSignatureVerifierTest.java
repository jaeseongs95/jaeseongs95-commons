// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.EdECPoint;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.crypto.SshSignatureException.Reason;
import io.github.jaeseongs95.commons.test.TestSshSignatures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * OpenSSH signatures. The vectors in {@code sshsig/} are made by OpenSSH with keys that were not kept:
 * <pre>
 * ssh-keygen -t ed25519 -N "" -C test-a -f keyA                                      # signer.pub
 * ssh-keygen -t ed25519 -N "" -C test-b -f keyB                                      # other-signer.pub
 * ssh-keygen -Y sign -f keyA -n release-files SHA256SUMS                             # valid-sha512.sig
 * ssh-keygen -Y sign -f keyA -n release-files -O hashalg=sha256 SHA256SUMS           # valid-sha256.sig
 * ssh-keygen -Y sign -f keyB -n release-files SHA256SUMS                             # other-key.sig
 * ssh-keygen -Y sign -f keyA -n other-namespace SHA256SUMS                           # other-namespace.sig
 * </pre>
 * The variants of a field that no OpenSSH release would make come from {@link TestSshSignatures}.
 */
@VeridgerKind("SEC")
class SshSignatureVerifierTest {
    private static final String NAMESPACE = "release-files";
    private static final int MAX = 16_384;

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = SshSignatureVerifierTest.class.getResourceAsStream("sshsig/" + name)) {
            assertNotNull(in, name);
            return in.readAllBytes();
        }
    }

    private static String ascii(byte[] bytes) {
        return StandardCharsets.US_ASCII.decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static SshSignatureVerifier verifier(String keyLine) {
        return new SshSignatureVerifier(keyLine, NAMESPACE, MAX);
    }

    private static SshSignatureVerifier verifierOfTestKey() throws IOException {
        return verifier(ascii(resource("signer.pub")));
    }

    private static void assertRefused(SshSignatureVerifier verifier, byte[] message, byte[] signature, String reason) {
        assertEquals("SSH signature " + reason, assertThrows(IOException.class, () -> verifier.verify(message, signature)).getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0072")
    void signaturesOfOpenSshVerify() throws IOException {
        byte[] sums = resource("SHA256SUMS");
        SshSignatureVerifier verifier = verifierOfTestKey();
        byte[] sha512 = resource("valid-sha512.sig");
        byte[] sha256 = resource("valid-sha256.sig");
        byte[] crlf = (ascii(sha512).replace("\n", "\r\n") + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII);

        assertDoesNotThrow(() -> verifier.verify(sums, sha512));
        assertDoesNotThrow(() -> verifier.verify(sums, sha256));
        assertDoesNotThrow(() -> verifier.verify(sums, crlf));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0073")
    void aChangedMessageIsRefused() throws IOException {
        byte[] sums = resource("SHA256SUMS");
        byte[] changed = sums.clone();
        changed[0] = (byte) (changed[0] == '1' ? '2' : '1');
        byte[] withoutLastNewline = Arrays.copyOf(sums, sums.length - 1);
        byte[] withCr = ascii(sums).replace("\n", "\r\n").getBytes(StandardCharsets.US_ASCII);
        SshSignatureVerifier verifier = verifierOfTestKey();
        byte[] signature = resource("valid-sha512.sig");

        for (byte[] message : new byte[][] {changed, withoutLastNewline, withCr, new byte[0]}) {
            assertRefused(verifier, message, signature, "does not match the message");
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0074")
    void anotherKeyOrNamespaceIsRefused() throws IOException {
        byte[] sums = resource("SHA256SUMS");
        SshSignatureVerifier verifier = verifierOfTestKey();
        byte[] otherKey = resource("other-key.sig");

        assertRefused(verifier, sums, otherKey, "is not from the pinned key");
        assertRefused(verifier, sums, resource("other-namespace.sig"), "is not in the expected namespace");
        // the signature of the other key verifies for the other key: the refusal is the pinned key, not a broken vector
        SshSignatureVerifier other = verifier(ascii(resource("other-signer.pub")));
        assertDoesNotThrow(() -> other.verify(sums, otherKey));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0075")
    void aMissingOrMalformedFileIsRefused() throws IOException {
        byte[] sums = resource("SHA256SUMS");
        String valid = ascii(resource("valid-sha512.sig"));
        SshSignatureVerifier verifier = verifierOfTestKey();

        assertRefused(verifier, sums, new byte[0], "is missing or has an unusable size");
        assertRefused(verifier, sums, new byte[MAX + 1], "is missing or has an unusable size");
        for (String text : new String[] {"not a signature", valid.replace("-----BEGIN SSH SIGNATURE-----", ""), valid.replace("-----END SSH SIGNATURE-----", ""),
                valid.replace("U1NIU0lH", "!!!!!!!!"), "-----BEGIN SSH SIGNATURE-----\n-----END SSH SIGNATURE-----\n", valid.substring(0, valid.length() / 2)}) {
            assertThrows(IOException.class, () -> verifier.verify(sums, text.getBytes(StandardCharsets.US_ASCII)), text);
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0076")
    void wrongFieldsAreRefused() {
        KeyPair key = TestSshSignatures.newKey();
        SshSignatureVerifier verifier = verifier(TestSshSignatures.authorizedKey(key));
        byte[] message = "manifest".getBytes(StandardCharsets.US_ASCII);
        byte[] signer = TestSshSignatures.publicBlob(key);
        byte[] raw = TestSshSignatures.rawSignature(key, NAMESPACE, "sha512", message);
        byte[] none = new byte[0];

        assertDoesNotThrow(() -> verifier.verify(message, TestSshSignatures.sign(key, NAMESPACE, message)));
        assertDoesNotThrow(() -> verifier.verify(message, TestSshSignatures.sign(key, NAMESPACE, "sha256", message)));

        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIX", 1, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, none), "has an unknown magic or version");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 2, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, none), "has an unknown magic or version");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, new byte[] {0}), "has data after the signature");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, new byte[] {1}, "sha512", "ssh-ed25519", raw, none),
                "has data in the reserved field");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha1", "ssh-ed25519",
                TestSshSignatures.rawSignature(key, NAMESPACE, "sha256", message), none), "uses an unsupported hash");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-rsa", raw, none), "is not an Ed25519 signature");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-ed25519", Arrays.copyOf(raw, 63), none),
                "is not an Ed25519 signature");
        // the hash field names SHA-256 but the signature is over SHA-512: the signed data differs
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha256", "ssh-ed25519", raw, none), "does not match the message");
        assertBlobRefused(verifier, message, TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE + "-x", "sha512", "ssh-ed25519", raw, none), "is not in the expected namespace");
        assertRefused(verifier, message, TestSshSignatures.sign(TestSshSignatures.newKey(), NAMESPACE, message), "is not from the pinned key");
        // a blob that ends in the middle of a field, and a length that runs past the end
        byte[] whole = TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, none);
        assertThrows(IOException.class, () -> verifier.verify(message, TestSshSignatures.armor(Arrays.copyOf(whole, whole.length - 5))));
        byte[] negative = whole.clone();
        negative[10] = (byte) 0xFF;
        assertThrows(IOException.class, () -> verifier.verify(message, TestSshSignatures.armor(negative)));
    }

    private static void assertBlobRefused(SshSignatureVerifier verifier, byte[] message, byte[] blob, String reason) {
        assertRefused(verifier, message, TestSshSignatures.armor(blob), reason);
    }

    // TODO-CASE Every refusal of a signature says which one it is by a reason, so a caller can word it its own way.
    @Test
    void everyRefusalHasItsReason() throws IOException {
        KeyPair key = TestSshSignatures.newKey();
        SshSignatureVerifier verifier = verifier(TestSshSignatures.authorizedKey(key));
        byte[] message = "manifest".getBytes(StandardCharsets.US_ASCII);
        byte[] signer = TestSshSignatures.publicBlob(key);
        byte[] raw = TestSshSignatures.rawSignature(key, NAMESPACE, "sha512", message);
        byte[] none = new byte[0];
        Map<SshSignatureException.Reason, byte[]> refused = new EnumMap<>(SshSignatureException.Reason.class);
        refused.put(Reason.UNUSABLE_SIZE, none);
        refused.put(Reason.MALFORMED, "not a signature".getBytes(StandardCharsets.US_ASCII));
        refused.put(Reason.MAGIC_VERSION, TestSshSignatures.armor(TestSshSignatures.blob("SSHSIG", 2, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, none)));
        refused.put(Reason.TRAILING_DATA, TestSshSignatures.armor(TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-ed25519", raw, new byte[] {0})));
        refused.put(Reason.RESERVED, TestSshSignatures.armor(TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, new byte[] {1}, "sha512", "ssh-ed25519", raw, none)));
        refused.put(Reason.OTHER_KEY, TestSshSignatures.sign(TestSshSignatures.newKey(), NAMESPACE, message));
        refused.put(Reason.OTHER_NAMESPACE, TestSshSignatures.sign(key, NAMESPACE + "-x", message));
        refused.put(Reason.UNSUPPORTED_HASH, TestSshSignatures.armor(TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha1", "ssh-ed25519", raw, none)));
        refused.put(Reason.NOT_ED25519, TestSshSignatures.armor(TestSshSignatures.blob("SSHSIG", 1, signer, NAMESPACE, "sha512", "ssh-rsa", raw, none)));
        refused.put(Reason.MISMATCH, TestSshSignatures.sign(key, NAMESPACE, "another".getBytes(StandardCharsets.US_ASCII)));

        assertEquals(EnumSet.allOf(Reason.class), refused.keySet());
        refused.forEach((reason, signature) -> assertEquals(reason,
                assertThrows(SshSignatureException.class, () -> verifier.verify(message, signature)).reason(), reason.name()));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0077")
    void onlyAnEd25519KeyANamespaceAndALimitMakeAVerifier() {
        String notAKey = "the signing key is not an ssh-ed25519 public key";
        assertEquals(notAKey, assertThrows(IllegalArgumentException.class, () -> verifier("")).getMessage());
        assertEquals(notAKey, assertThrows(IllegalArgumentException.class, () -> verifier("ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQ")).getMessage());
        // the type field says ed25519 but the blob is of another type, is short, or has data after the key
        byte[] other = TestSshSignatures.publicBlob(TestSshSignatures.newKey());
        byte[] otherType = other.clone();
        otherType[4 + 4] = 'x';
        for (byte[] bad : new byte[][] {otherType, Arrays.copyOf(other, other.length - 1), Arrays.copyOf(other, other.length + 1)}) {
            String message = assertThrows(IllegalArgumentException.class, () -> verifier("ssh-ed25519 " + Base64.getEncoder().encodeToString(bad))).getMessage();
            assertTrue(message.equals(notAKey) || "truncated".equals(message), message);
        }
        for (int length : new int[] {31, 33}) {
            String line = "ssh-ed25519 " + Base64.getEncoder().encodeToString(TestSshSignatures.publicBlobOf(new byte[length]));
            assertEquals(notAKey, assertThrows(IllegalArgumentException.class, () -> verifier(line)).getMessage());
        }
        String keyLine = TestSshSignatures.authorizedKey(TestSshSignatures.newKey());
        assertThrows(IllegalArgumentException.class, () -> new SshSignatureVerifier(keyLine, "", MAX));
        assertThrows(IllegalArgumentException.class, () -> new SshSignatureVerifier(keyLine, NAMESPACE, 0));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0078")
    void bothPointParitiesVerify() {
        byte[] message = "m".getBytes(StandardCharsets.US_ASCII);
        boolean odd = false;
        boolean even = false;
        // the parity of a new key is even or odd with equal chance: 64 keys miss one of the two once in 2^63 runs
        for (int i = 0; i < 64 && !(odd && even); i++) {
            KeyPair key = TestSshSignatures.newKey();
            EdECPoint point = ((EdECPublicKey) key.getPublic()).getPoint();
            odd |= point.isXOdd();
            even |= !point.isXOdd();
            SshSignatureVerifier verifier = verifier(TestSshSignatures.authorizedKey(key));
            assertDoesNotThrow(() -> verifier.verify(message, TestSshSignatures.sign(key, NAMESPACE, message)));
        }
        assertTrue(odd && even, "keys of both parities were tried");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0079")
    void armorAndLengthEdges() throws IOException {
        byte[] sums = resource("SHA256SUMS");
        String valid = ascii(resource("valid-sha512.sig"));
        String[] lines = valid.strip().split("\\R");
        String body = String.join("\n\n", Arrays.stream(lines, 1, lines.length - 1).map(line -> "   " + line + "   ").toList());
        byte[] spaced = (lines[0] + "\n\n" + body + "\n\n" + lines[lines.length - 1] + "\n\n").getBytes(StandardCharsets.US_ASCII);
        SshSignatureVerifier testKey = verifierOfTestKey();
        byte[] inner = valid.replaceFirst("(?m)^(.{10})", "$1 ").getBytes(StandardCharsets.US_ASCII);

        assertDoesNotThrow(() -> testKey.verify(sums, spaced));
        assertThrows(IOException.class, () -> testKey.verify(sums, inner));

        KeyPair key = TestSshSignatures.newKey();
        SshSignatureVerifier verifier = verifier(TestSshSignatures.authorizedKey(key));
        byte[] message = "m".getBytes(StandardCharsets.US_ASCII);
        byte[] huge = TestSshSignatures.blob("SSHSIG", 1, TestSshSignatures.publicBlob(key), NAMESPACE, "sha512", "ssh-ed25519",
                TestSshSignatures.rawSignature(key, NAMESPACE, "sha512", message), new byte[0]);
        // the length of the signer string (after the magic and the version) is 0x7FFFFFFF, far past the end
        huge[10] = 0x7F;
        huge[11] = (byte) 0xFF;
        huge[12] = (byte) 0xFF;
        huge[13] = (byte) 0xFF;
        assertThrows(IOException.class, () -> verifier.verify(message, TestSshSignatures.armor(huge)));
    }
}
