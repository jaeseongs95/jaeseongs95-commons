// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.EdECPublicKey;
import java.util.Base64;

/**
 * Makes OpenSSH signatures ({@code PROTOCOL.sshsig}) with a key of the test, and the many variants of a signature (another key, another namespace, a wrong field) that a
 * verifier has to refuse. It only makes signatures: it verifies nothing and depends on no verifier.
 */
public final class TestSshSignatures {

    private TestSshSignatures() {
    }

    /**
     * A new Ed25519 key pair.
     *
     * @return the pair
     */
    public static KeyPair newKey() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The public key as a line of {@code authorized_keys}.
     *
     * @param key the pair
     * @return the line
     */
    public static String authorizedKey(KeyPair key) {
        return "ssh-ed25519 " + Base64.getEncoder().encodeToString(publicBlob(key)) + " test-key";
    }

    /**
     * The signature file of {@code message} in the namespace, with SHA-512, as {@code ssh-keygen -Y sign} makes it.
     *
     * @param key the signing pair
     * @param namespace the namespace
     * @param message what is signed
     * @return the file bytes
     */
    public static byte[] sign(KeyPair key, String namespace, byte[] message) {
        return sign(key, namespace, "sha512", message);
    }

    /**
     * The signature file of {@code message} in the given namespace with the given hash algorithm.
     *
     * @param key the signing pair
     * @param namespace the namespace
     * @param hashAlgorithm {@code sha512} or {@code sha256}
     * @param message what is signed
     * @return the file bytes
     */
    public static byte[] sign(KeyPair key, String namespace, String hashAlgorithm, byte[] message) {
        return armor(blob("SSHSIG", 1, publicBlob(key), namespace, hashAlgorithm, "ssh-ed25519",
                rawSignature(key, namespace, hashAlgorithm, message), new byte[0]));
    }

    /**
     * The raw Ed25519 signature over the data that PROTOCOL.sshsig defines.
     *
     * @param key the signing pair
     * @param namespace the namespace
     * @param hashAlgorithm {@code sha512} or {@code sha256}
     * @param message what is signed
     * @return 64 bytes
     */
    public static byte[] rawSignature(KeyPair key, String namespace, String hashAlgorithm, byte[] message) {
        try {
            String jca = "sha512".equals(hashAlgorithm) ? "SHA-512" : "SHA-256";
            byte[] hash = MessageDigest.getInstance(jca).digest(message);
            ByteArrayOutputStream signed = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(signed);
            out.write("SSHSIG".getBytes(StandardCharsets.US_ASCII));
            string(out, namespace.getBytes(StandardCharsets.UTF_8));
            string(out, new byte[0]);
            string(out, hashAlgorithm.getBytes(StandardCharsets.US_ASCII));
            string(out, hash);
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(key.getPrivate());
            signature.update(signed.toByteArray());
            return signature.sign();
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The binary signature blob with every field given, so that a test can make any field wrong.
     *
     * @param magic magic preamble
     * @param version version number
     * @param signer public key blob
     * @param namespace namespace
     * @param hashAlgorithm hash algorithm name
     * @param signatureType signature type
     * @param rawSignature signature bytes
     * @param trailing bytes after the blob
     * @return the blob
     */
    public static byte[] blob(String magic, int version, byte[] signer, String namespace, String hashAlgorithm,
            String signatureType, byte[] rawSignature, byte[] trailing) {
        return blob(magic, version, signer, namespace, new byte[0], hashAlgorithm, signatureType, rawSignature, trailing);
    }

    /**
     * As the other {@code blob}, with the bytes of the reserved field, which a signature leaves empty.
     *
     * @param magic magic preamble
     * @param version version number
     * @param signer public key blob
     * @param namespace namespace
     * @param reserved reserved field
     * @param hashAlgorithm hash algorithm name
     * @param signatureType signature type
     * @param rawSignature signature bytes
     * @param trailing bytes after the blob
     * @return the blob
     */
    public static byte[] blob(String magic, int version, byte[] signer, String namespace, byte[] reserved,
            String hashAlgorithm, String signatureType, byte[] rawSignature, byte[] trailing) {
        try {
            ByteArrayOutputStream inner = new ByteArrayOutputStream();
            DataOutputStream signatureFields = new DataOutputStream(inner);
            string(signatureFields, signatureType.getBytes(StandardCharsets.US_ASCII));
            string(signatureFields, rawSignature);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.write(magic.getBytes(StandardCharsets.US_ASCII));
            out.writeInt(version);
            string(out, signer);
            string(out, namespace.getBytes(StandardCharsets.UTF_8));
            string(out, reserved);
            string(out, hashAlgorithm.getBytes(StandardCharsets.US_ASCII));
            string(out, inner.toByteArray());
            out.write(trailing);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The text of a {@code .sig} file around a blob.
     *
     * @param blob the signature blob
     * @return the file bytes
     */
    public static byte[] armor(byte[] blob) {
        String body = Base64.getEncoder().encodeToString(blob);
        StringBuilder text = new StringBuilder("-----BEGIN SSH SIGNATURE-----\n");
        for (int i = 0; i < body.length(); i += 70) {
            text.append(body, i, Math.min(body.length(), i + 70)).append('\n');
        }
        return text.append("-----END SSH SIGNATURE-----\n").toString().getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * The wire form of a public key: {@code string "ssh-ed25519"} and {@code string key}.
     *
     * @param key the pair
     * @return the blob
     */
    public static byte[] publicBlob(KeyPair key) {
        EdECPublicKey publicKey = (EdECPublicKey) key.getPublic();
        byte[] y = publicKey.getPoint().getY().toByteArray();
        byte[] raw = new byte[32];
        for (int i = 0; i < y.length && i < 32; i++) {
            raw[i] = y[y.length - 1 - i];
        }
        if (publicKey.getPoint().isXOdd()) {
            raw[31] |= (byte) 0x80;
        }
        return publicBlobOf(raw);
    }

    /**
     * The wire form of a public key with the given key bytes, of any length (a test makes a wrong length).
     *
     * @param raw key bytes
     * @return the blob
     */
    public static byte[] publicBlobOf(byte[] raw) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            string(out, "ssh-ed25519".getBytes(StandardCharsets.US_ASCII));
            string(out, raw);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void string(DataOutputStream out, byte[] value) throws IOException {
        out.writeInt(value.length);
        out.write(value);
    }
}
