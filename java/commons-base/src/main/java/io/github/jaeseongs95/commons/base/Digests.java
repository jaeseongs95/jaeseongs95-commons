// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;

/**
 * The one place an SHA-256 digest and an HMAC-SHA256 are made. The JDK's {@link MessageDigest}, {@link Mac} and {@link HexFormat} do the work; this class
 * only fixes the algorithm and the text encoding, so a digest written by one module is the one another module computes. It holds no state: a {@code MessageDigest} and a
 * {@code Mac} are not thread-safe, so each call takes its own from the JDK's provider.
 */
public final class Digests {
    private static final String SHA_256 = "SHA-256";
    private static final String HMAC_SHA_256 = "HmacSHA256";

    private Digests() {
    }

    /**
     * What writes the bytes of {@link #stream}.
     *
     * @param <E> what the writing throws
     */
    @FunctionalInterface
    public interface StreamSource<E extends Exception> {
        /**
         * Writes the bytes to digest, in any number of pieces.
         *
         * @param out takes the bytes into the digest; it keeps nothing of them
         * @throws E when producing the bytes fails
         */
        void writeTo(OutputStream out) throws E;
    }

    /**
     * Computes the SHA-256 digest of what {@code source} writes, in lower-case hex, without holding the bytes in memory.
     *
     * @param <E> what the source throws, which reaches the caller unchanged
     * @param source writes the bytes
     * @return the lower-case hexadecimal SHA-256 digest
     * @throws NullPointerException when {@code source} is {@code null}
     * @throws E when the source fails
     */
    public static <E extends Exception> String stream(StreamSource<E> source) throws E {
        Objects.requireNonNull(source, "source");
        MessageDigest digest = newSha256();
        source.writeTo(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
        return HexFormat.of().formatHex(digest.digest());
    }

    /** The target of {@link #copy} did not take the bytes: a failure to write, which is no fault of what was read. The cause is the failure of the target. */
    public static final class TargetWriteException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        private TargetWriteException(IOException cause) {
            super("The target did not take the bytes", cause);
        }
    }

    /**
     * Writes what {@code source} writes to {@code target} and computes the SHA-256 digest of the bytes that the target took, in lower-case hex. The target is not closed.
     * A failure of the target is told apart from one of the source: it is thrown as {@link TargetWriteException}, also when the source caught it and threw something else,
     * which is then suppressed in it, or threw nothing.
     *
     * @param <E> what the source throws, which reaches the caller unchanged unless the target failed
     * @param source writes the bytes
     * @param target takes them
     * @return the lower-case hexadecimal SHA-256 digest
     * @throws NullPointerException when {@code source} or {@code target} is {@code null}
     * @throws TargetWriteException when the target fails
     * @throws E when the source fails
     */
    public static <E extends Exception> String copy(StreamSource<E> source, OutputStream target) throws E, TargetWriteException {
        Objects.requireNonNull(source, "source");
        DigestedTarget out = new DigestedTarget(Objects.requireNonNull(target, "target"));
        try {
            source.writeTo(out);
        } catch (Exception failure) {
            TargetWriteException refused = out.refused;
            if (refused == null) {
                throw failure;
            }
            if (failure != refused) {
                refused.addSuppressed(failure);
            }
            throw refused;
        }
        if (out.refused != null) {
            throw out.refused;
        }
        return HexFormat.of().formatHex(out.digest.digest());
    }

    /** Passes the bytes on to a target, takes those it accepted into the digest and keeps its first failure; nothing is written after it. */
    private static final class DigestedTarget extends OutputStream {
        private final OutputStream target;
        private final MessageDigest digest = newSha256();
        private @Nullable TargetWriteException refused;

        DigestedTarget(OutputStream target) {
            this.target = target;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            requireTaking();
            try {
                target.write(bytes, offset, length);
            } catch (IOException failure) {
                throw refuse(failure);
            }
            digest.update(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            requireTaking();
            try {
                target.flush();
            } catch (IOException failure) {
                throw refuse(failure);
            }
        }

        private void requireTaking() throws TargetWriteException {
            if (refused != null) {
                throw refused;
            }
        }

        private TargetWriteException refuse(IOException failure) {
            TargetWriteException wrapped = new TargetWriteException(failure);
            refused = wrapped;
            return wrapped;
        }
    }

    /**
     * The bytes that a digest of a text is taken over: UTF-8, where half of a surrogate pair that stands alone, which has no UTF-8 form and would be replaced by {@code ?}
     * in every such case, takes the three bytes of its code point ({@code ED A0 80} for U+D800). Two different texts so never give the same bytes; a well-formed text gives its
     * UTF-8.
     *
     * @param text the text
     * @return a new array of its bytes
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static byte[] textBytes(String text) {
        Objects.requireNonNull(text, "text");
        if (StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
            return text.getBytes(StandardCharsets.UTF_8);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        text.codePoints().forEach(cp -> {
            if (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE) {
                bytes.write(0xE0 | cp >> 12);
                bytes.write(0x80 | cp >> 6 & 0x3F);
                bytes.write(0x80 | cp & 0x3F);
            } else {
                bytes.writeBytes(Character.toString(cp).getBytes(StandardCharsets.UTF_8));
            }
        });
        return bytes.toByteArray();
    }

    /**
     * Computes the SHA-256 digest of the text's bytes ({@link #textBytes}) in lower-case hex.
     *
     * @param text the text to digest
     * @return the lower-case hexadecimal SHA-256 digest
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static String sha256Hex(String text) {
        return HexFormat.of().formatHex(sha256(textBytes(text)));
    }

    /**
     * Computes the SHA-256 digest of the bytes in lower-case hex.
     *
     * @param bytes the bytes to digest
     * @return the lower-case hexadecimal SHA-256 digest
     * @throws NullPointerException when {@code bytes} is {@code null}
     */
    public static String sha256Hex(byte[] bytes) {
        return HexFormat.of().formatHex(sha256(bytes));
    }

    /**
     * Computes the SHA-256 digest of the bytes.
     *
     * @param bytes the bytes to digest
     * @return the 32-byte SHA-256 digest
     * @throws NullPointerException when {@code bytes} is {@code null}
     */
    public static byte[] sha256(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return newSha256().digest(bytes);
    }

    /**
     * Computes the SHA-256 digest of what the stream holds from here to its end, read in blocks; the stream is not closed.
     *
     * @param in the stream to read
     * @return the 32-byte SHA-256 digest
     * @throws NullPointerException when {@code in} is {@code null}
     * @throws IOException when reading the stream fails
     */
    public static byte[] sha256(InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        MessageDigest digest = newSha256();
        new DigestInputStream(in, digest).transferTo(OutputStream.nullOutputStream());
        return digest.digest();
    }

    /**
     * Returns a new SHA-256 digest for a caller that feeds it in pieces (a digest over several files, framed by the caller).
     * It is the only place the algorithm is looked up by name; the digest holds state and is not thread-safe, so each caller takes its own.
     *
     * @return a fresh SHA-256 {@link MessageDigest}
     */
    public static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance(SHA_256);
        } catch (GeneralSecurityException cause) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", cause);
        }
    }

    /**
     * Computes the HMAC-SHA256 of the parts, one after the other, under the key.
     *
     * @param key the non-empty HMAC key bytes
     * @param parts the input chunks to authenticate in order
     * @return the 32-byte HMAC-SHA256 tag
     * @throws NullPointerException when {@code key}, {@code parts}, or any element of {@code parts} is {@code null}
     * @throws IllegalArgumentException when {@code key} is empty
     */
    public static byte[] hmacSha256(byte[] key, byte[]... parts) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(parts, "parts");
        for (byte[] part : parts) {
            Objects.requireNonNull(part, "parts element");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA_256);
            mac.init(new SecretKeySpec(key, HMAC_SHA_256));
            for (byte[] part : parts) {
                mac.update(part);
            }
            return mac.doFinal();
        } catch (GeneralSecurityException cause) {
            throw new IllegalStateException("HMAC-SHA256 is required by the Java platform", cause);
        }
    }

    /**
     * Computes the HMAC-SHA256 of the parts under a secret key: the key's bytes are revealed for this call only and cleared at its end.
     *
     * @param key the secret key
     * @param parts the input chunks to authenticate in order
     * @return the 32-byte HMAC-SHA256 tag
     * @throws NullPointerException when {@code key}, {@code parts}, or any element of {@code parts} is {@code null}
     * @throws IllegalStateException when {@code key} has been destroyed
     * @throws IllegalArgumentException when {@code key} holds no bytes
     */
    public static byte[] hmacSha256(SecretValue key, byte[]... parts) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(parts, "parts");
        for (byte[] part : parts) {
            Objects.requireNonNull(part, "parts element");
        }
        byte[] bytes = key.revealBytes();
        try {
            return hmacSha256(bytes, parts);
        } finally {
            SecretValue.clear(bytes);
        }
    }

    /**
     * Computes the HMAC-SHA256 of the text's bytes ({@link #textBytes}) under a secret key, in lower-case hex.
     *
     * @param key the secret key
     * @param text the text to authenticate
     * @return the lower-case hexadecimal HMAC-SHA256 tag
     * @throws NullPointerException when {@code key} or {@code text} is {@code null}
     * @throws IllegalStateException when {@code key} has been destroyed
     * @throws IllegalArgumentException when {@code key} holds no bytes
     */
    public static String hmacSha256Hex(SecretValue key, String text) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(text, "text");
        return HexFormat.of().formatHex(hmacSha256(key, textBytes(text)));
    }
}
