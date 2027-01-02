// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.spec.EdECPoint;
import java.security.spec.EdECPublicKeySpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.NamedParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * Verifies an OpenSSH signature ({@code ssh-keygen -Y sign}, the format {@code PROTOCOL.sshsig}) of one pinned Ed25519 key in one namespace. Only what that key makes is accepted:
 * the namespace, SHA-256 or SHA-512 as the hash of the message, an empty reserved field and nothing after the signature. Every other input is refused. The key and the namespace are
 * the caller's and are given once: a signature does not name the key it is checked with.
 */
public final class SshSignatureVerifier {
    private static final String KEY_TYPE = "ssh-ed25519";
    private static final byte[] MAGIC = "SSHSIG".getBytes(StandardCharsets.US_ASCII);
    private static final int SIGNATURE_VERSION = 1;
    private static final int ED25519_KEY_BYTES = 32;
    private static final int ED25519_SIGNATURE_BYTES = 64;
    private static final String ARMOR_BEGIN = "-----BEGIN SSH SIGNATURE-----";
    private static final String ARMOR_END = "-----END SSH SIGNATURE-----";

    private final byte[] publicKeyBlob;
    private final PublicKey publicKey;
    private final byte[] namespace;
    private final int maxSignatureBytes;

    /**
     * Creates a verifier of one key and one namespace.
     *
     * @param authorizedKeyLine the key as a line of {@code authorized_keys} ({@code ssh-ed25519 <base64> [comment]})
     * @param namespace the namespace the signatures must be in ({@code ssh-keygen -Y sign -n})
     * @param maxSignatureBytes the largest signature file that is read
     * @throws IllegalArgumentException when the line is no Ed25519 public key, the namespace is empty or the limit is less than 1
     */
    public SshSignatureVerifier(String authorizedKeyLine, String namespace, int maxSignatureBytes) {
        String[] fields = authorizedKeyLine.strip().split("\\s+");
        if (fields.length < 2 || !KEY_TYPE.equals(fields[0])) {
            throw new IllegalArgumentException("the signing key is not an ssh-ed25519 public key");
        }
        this.publicKeyBlob = Base64.getDecoder().decode(fields[1]);
        Reader blob = new Reader(publicKeyBlob);
        String type = ascii(blob.string());
        byte[] raw = blob.string();
        if (!KEY_TYPE.equals(type) || raw.length != ED25519_KEY_BYTES || blob.hasMore()) {
            throw new IllegalArgumentException("the signing key is not an ssh-ed25519 public key");
        }
        this.publicKey = decodePoint(raw);
        Objects.requireNonNull(namespace, "namespace");
        if (namespace.isEmpty()) {
            throw new IllegalArgumentException("a namespace is required");
        }
        this.namespace = namespace.getBytes(StandardCharsets.UTF_8);
        if (maxSignatureBytes < 1) {
            throw new IllegalArgumentException("maxSignatureBytes must be at least 1");
        }
        this.maxSignatureBytes = maxSignatureBytes;
    }

    /**
     * Verifies that {@code armoredSignature} (the content of a {@code .sig} file) is a signature of {@code message} made with the pinned key in the namespace.
     *
     * @param message what was signed
     * @param armoredSignature the signature file
     * @throws SshSignatureException when the signature is missing, too large, malformed, from another key or namespace, or does not match; its reason and its message say which
     */
    public void verify(byte[] message, byte[] armoredSignature) throws SshSignatureException {
        if (armoredSignature.length == 0 || armoredSignature.length > maxSignatureBytes) {
            throw new SshSignatureException(SshSignatureException.Reason.UNUSABLE_SIZE);
        }
        try {
            check(message, decodeArmor(armoredSignature));
        } catch (IllegalArgumentException | GeneralSecurityException malformed) {
            throw new SshSignatureException(SshSignatureException.Reason.MALFORMED, malformed);
        }
    }

    private void check(byte[] message, byte[] blob) throws GeneralSecurityException, SshSignatureException {
        Reader in = new Reader(blob);
        if (!Arrays.equals(MAGIC, in.fixed(MAGIC.length)) || in.integer() != SIGNATURE_VERSION) {
            throw new SshSignatureException(SshSignatureException.Reason.MAGIC_VERSION);
        }
        byte[] signer = in.string();
        byte[] signedNamespace = in.string();
        byte[] reserved = in.string();
        String hashAlgorithm = ascii(in.string());
        byte[] signature = in.string();
        if (in.hasMore()) {
            throw new SshSignatureException(SshSignatureException.Reason.TRAILING_DATA);
        }
        if (reserved.length != 0) {
            throw new SshSignatureException(SshSignatureException.Reason.RESERVED);
        }
        if (!MessageDigest.isEqual(publicKeyBlob, signer)) {
            throw new SshSignatureException(SshSignatureException.Reason.OTHER_KEY);
        }
        if (!Arrays.equals(namespace, signedNamespace)) {
            throw new SshSignatureException(SshSignatureException.Reason.OTHER_NAMESPACE);
        }
        MessageDigest digest = MessageDigest.getInstance(jcaName(hashAlgorithm));
        Reader inner = new Reader(signature);
        String type = ascii(inner.string());
        byte[] raw = inner.string();
        if (!KEY_TYPE.equals(type) || raw.length != ED25519_SIGNATURE_BYTES || inner.hasMore()) {
            throw new SshSignatureException(SshSignatureException.Reason.NOT_ED25519);
        }
        if (!Ed25519.verifies(publicKey, signedData(hashAlgorithm, digest.digest(message)), raw)) {
            throw new SshSignatureException(SshSignatureException.Reason.MISMATCH);
        }
    }

    private static String ascii(byte[] bytes) {
        return StandardCharsets.US_ASCII.decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static String jcaName(String hashAlgorithm) throws SshSignatureException {
        return switch (hashAlgorithm) {
            case "sha512" -> "SHA-512";
            case "sha256" -> "SHA-256";
            default -> throw new SshSignatureException(SshSignatureException.Reason.UNSUPPORTED_HASH);
        };
    }

    /** The data that is signed: the magic and the namespace, the empty reserved field, the hash algorithm and the hash of the message. */
    private byte[] signedData(String hashAlgorithm, byte[] messageHash) {
        byte[] algorithm = hashAlgorithm.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer out = ByteBuffer.allocate(MAGIC.length + 4 * Integer.BYTES + namespace.length + algorithm.length + messageHash.length);
        out.put(MAGIC);
        putString(out, namespace);
        putString(out, new byte[0]);
        putString(out, algorithm);
        putString(out, messageHash);
        return out.array();
    }

    private static void putString(ByteBuffer out, byte[] value) {
        out.putInt(value.length).put(value);
    }

    private static byte[] decodeArmor(byte[] armored) {
        String[] lines = ascii(armored).strip().split("\\R", -1);
        if (lines.length < 3 || !ARMOR_BEGIN.equals(lines[0].strip()) || !ARMOR_END.equals(lines[lines.length - 1].strip())) {
            throw new IllegalArgumentException("not an SSH signature");
        }
        StringBuilder body = new StringBuilder();
        for (int i = 1; i < lines.length - 1; i++) {
            body.append(lines[i].strip());
        }
        return Base64.getDecoder().decode(body.toString());
    }

    /** The point of an Ed25519 public key (RFC 8032): the little-endian y with the parity of x in the top bit. */
    private static PublicKey decodePoint(byte[] raw) {
        byte[] reversed = new byte[raw.length];
        for (int i = 0; i < raw.length; i++) {
            reversed[i] = raw[raw.length - 1 - i];
        }
        boolean xOdd = (reversed[0] & 0x80) != 0;
        reversed[0] &= 0x7f;
        try {
            return KeyFactory.getInstance("Ed25519").generatePublic(new EdECPublicKeySpec(NamedParameterSpec.ED25519, new EdECPoint(xOdd, new BigInteger(1, reversed))));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException unusable) {
            throw new IllegalArgumentException("the signing key is not a usable Ed25519 key", unusable);
        }
    }

    /** Reads the SSH wire types of a signature: a big-endian {@code uint32} and a {@code string} that a {@code uint32} length leads. */
    private record Reader(ByteBuffer in) {
        Reader(byte[] bytes) {
            this(ByteBuffer.wrap(bytes));
        }

        byte[] fixed(int length) {
            if (in.remaining() < length) {
                throw new IllegalArgumentException("truncated");
            }
            byte[] out = new byte[length];
            in.get(out);
            return out;
        }

        int integer() {
            if (in.remaining() < Integer.BYTES) {
                throw new IllegalArgumentException("truncated");
            }
            return in.getInt();
        }

        byte[] string() {
            int length = integer();
            if (length < 0 || length > in.remaining()) {
                throw new IllegalArgumentException("truncated");
            }
            return fixed(length);
        }

        boolean hasMore() {
            return in.hasRemaining();
        }
    }
}
