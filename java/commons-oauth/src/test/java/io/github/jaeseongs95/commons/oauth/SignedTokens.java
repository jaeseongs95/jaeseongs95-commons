// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;

/** Keys and signed tokens of a test, made with the JDK only. */
final class SignedTokens {

    static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();
    static final KeyPair RSA = rsa(2048);
    static final KeyPair EC = ec("secp256r1");

    private SignedTokens() {
    }

    static KeyPair rsa(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static KeyPair ec(String curve) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(curve));
            return generator.generateKeyPair();
        } catch (GeneralSecurityException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String input(String header, String payload) {
        return URL.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "." + URL.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] signature(String algorithm, PrivateKey key, String input) {
        try {
            Signature signature = Signature.getInstance(algorithm);
            signature.initSign(key);
            signature.update(input.getBytes(StandardCharsets.US_ASCII));
            return signature.sign();
        } catch (GeneralSecurityException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String rs256(String header, String payload, PrivateKey key) {
        String input = input(header, payload);
        return input + "." + URL.encodeToString(signature("SHA256withRSA", key, input));
    }

    static String es256(String header, String payload, PrivateKey key) {
        String input = input(header, payload);
        return input + "." + URL.encodeToString(signature("SHA256withECDSAinP1363Format", key, input));
    }

    /** The other valid signature of the same content: {@code s} replaced by the order of P-256 minus {@code s}. */
    static String otherSignature(String token) {
        int dot = token.lastIndexOf('.');
        byte[] signature = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        BigInteger order = ((ECPublicKey) EC.getPublic()).getParams().getOrder();
        byte[] s = order.subtract(new BigInteger(1, Arrays.copyOfRange(signature, 32, 64))).toByteArray();
        byte[] other = signature.clone();
        Arrays.fill(other, 32, 64, (byte) 0);
        int length = Math.min(s.length, 32);
        System.arraycopy(s, s.length - length, other, 64 - length, length);
        return token.substring(0, dot + 1) + URL.encodeToString(other);
    }

    static String unsigned(BigInteger value) {
        byte[] raw = value.toByteArray();
        return URL.encodeToString(raw.length > 1 && raw[0] == 0 ? Arrays.copyOfRange(raw, 1, raw.length) : raw);
    }

    static String rsaJwk(String keyId, RSAPublicKey key) {
        return "{\"kty\":\"RSA\",\"kid\":\"" + keyId + "\",\"use\":\"sig\",\"alg\":\"RS256\",\"n\":\"" + unsigned(key.getModulus()) + "\",\"e\":\""
                + unsigned(key.getPublicExponent()) + "\"}";
    }

    static String ecJwk(String keyId, ECPublicKey key) {
        return "{\"kty\":\"EC\",\"kid\":\"" + keyId + "\",\"crv\":\"P-256\",\"x\":\"" + coordinate(key.getW().getAffineX()) + "\",\"y\":\""
                + coordinate(key.getW().getAffineY()) + "\"}";
    }

    private static String coordinate(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[32];
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, fixed, 32 - length, length);
        return URL.encodeToString(fixed);
    }
}
