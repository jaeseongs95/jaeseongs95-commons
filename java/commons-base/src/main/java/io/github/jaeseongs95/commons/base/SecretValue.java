// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Objects;

import javax.security.auth.Destroyable;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import org.jspecify.annotations.Nullable;

/**
 * A secret (a password, a token, an API key, a signing key, a pepper) that does not appear when it is printed, logged, put in an exception message or written as JSON: {@link #toString()}
 * is a fixed text, so is the text of every record that holds one, and a JSON writer is refused (the one way in is the JSON a person types, {@link #fromJson}). The bytes are copied in
 * and out, and {@link #reveal()} / {@link #revealBytes()} are the only ways to read them; their caller is the code that hands the secret to the library that needs it (the JDBC driver,
 * an HTTP header, an HMAC) and it clears the copy when it is done ({@link #clear(char[])}, {@link #clear(byte[])}). A value that is an intermediate (read from a file or a request only to
 * be handed on) is {@linkplain #destroy() destroyed} by the code that is done with it: its own bytes are overwritten and it can no longer be read ({@link Destroyable}, the JDK's
 * contract for an object that holds a secret). The limit: the bytes are overwritten, not guarded, so a copy that a library made before the call, a value nobody destroyed, a swapped
 * page and a memory dump are not defended against, and the value is not cleared on a garbage collection.
 *
 * <p>When {@link #destroy()} and a read run on different threads at once, the read gives the whole value or throws {@link IllegalStateException}; it never gives a partly overwritten one.
 *
 * <p>The bytes are held as bytes, so that a key that is no text (a pepper, a data key) is a secret too, and two secrets are compared in constant time ({@link MessageDigest#isEqual}).
 */
public final class SecretValue implements Destroyable {

    private final byte[] bytes;
    private volatile boolean destroyed;

    private SecretValue(byte[] bytes) {
        this.bytes = bytes;
    }

    /**
     * Wraps non-empty text as a secret stored in UTF-8 bytes.
     *
     * @param text the secret characters
     * @return a new {@code SecretValue} holding the UTF-8 encoding of {@code text}
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code text} is empty or holds an unpaired surrogate, which has no UTF-8 form
     */
    public static SecretValue of(CharSequence text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("A secret is not empty");
        }
        CharBuffer characters = CharBuffer.wrap(text);
        // Three bytes are the most one char takes in UTF-8. The buffer is this method's own, so that it can be cleared whether or not the text encodes.
        byte[] buffer = new byte[Math.multiplyExact(characters.remaining(), 3)];
        try {
            // A new encoder reports what it cannot encode; Charset.encode would put '?' in its place, and two different texts would be one secret.
            CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder();
            ByteBuffer encoded = ByteBuffer.wrap(buffer);
            CoderResult result = encoder.encode(characters, encoded, true);
            if (result.isUnderflow()) {
                result = encoder.flush(encoded);
            }
            if (!result.isUnderflow()) {
                throw new IllegalArgumentException("A secret is well-formed Unicode text");
            }
            return new SecretValue(Arrays.copyOf(buffer, encoded.position()));
        } finally {
            Arrays.fill(buffer, (byte) 0);
        }
    }

    /**
     * Wraps a defensive copy of non-empty bytes as a secret; the caller clears its own array.
     *
     * @param value the secret bytes
     * @return a new {@code SecretValue} holding a copy of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} is empty
     */
    public static SecretValue ofBytes(byte[] value) {
        Objects.requireNonNull(value, "value");
        if (value.length == 0) {
            throw new IllegalArgumentException("A secret is not empty");
        }
        return new SecretValue(value.clone());
    }

    /**
     * The one way a JSON text a person typed becomes a secret (a request payload, for example); every other JSON use of a secret is refused. An empty text is read as an empty value and
     * is not refused here: what a person typed is checked where the request is validated (a constraint of at least one character), so that an empty one is a violation of
     * the field that names it and not a failure of reading the body. A value made any other way ({@link #of}, {@link #ofBytes}) is never empty, and a caller that takes a value from this
     * method hands it to that check before it uses it.
     *
     * @param text the JSON string value
     * @return a {@code SecretValue} holding the UTF-8 encoding of {@code text}, possibly empty
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code text} holds an unpaired surrogate
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static SecretValue fromJson(String text) {
        Objects.requireNonNull(text, "text");
        return text.isEmpty() ? new SecretValue(new byte[0]) : of(text);
    }

    /** Overwrites the bytes of this value with zeros; after it {@link #reveal()} and {@link #revealBytes()} fail, and a second call does nothing. The one place that holds the value calls it when it is done with it. */
    @Override
    public synchronized void destroy() {
        destroyed = true;
        Arrays.fill(bytes, (byte) 0);
    }

    @Override
    public boolean isDestroyed() {
        return destroyed;
    }

    private void requireLive() {
        if (destroyed) {
            throw new IllegalStateException("The secret was destroyed");
        }
    }

    /**
     * Returns a copy of the characters decoded as UTF-8; the caller clears it with {@link #clear(char[])} when done.
     *
     * @return a newly allocated character array containing the secret
     * @throws IllegalStateException when this secret has been destroyed
     */
    public synchronized char[] reveal() {
        requireLive();
        CharBuffer decoded = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes));
        char[] copy = new char[decoded.remaining()];
        decoded.get(copy);
        Arrays.fill(decoded.array(), '\0');
        return copy;
    }

    /**
     * Returns a copy of the underlying bytes; the caller clears it with {@link #clear(byte[])} when done.
     *
     * @return a newly allocated byte array containing the secret
     * @throws IllegalStateException when this secret has been destroyed
     */
    public synchronized byte[] revealBytes() {
        requireLive();
        return bytes.clone();
    }

    /**
     * Returns whether this secret holds no bytes (possible only for {@link #fromJson}).
     *
     * @return {@code true} when {@link #length()} is {@code 0}
     */
    public boolean isEmpty() {
        return bytes.length == 0;
    }

    /**
     * Returns the number of bytes held by this secret.
     *
     * @return the byte length
     */
    public int length() {
        return bytes.length;
    }

    /**
     * Overwrites a copy that {@link #reveal()} gave.
     *
     * @param copy the character array to zero out
     * @throws NullPointerException when {@code copy} is {@code null}
     */
    public static void clear(char[] copy) {
        Objects.requireNonNull(copy, "copy");
        Arrays.fill(copy, '\0');
    }

    /**
     * Overwrites a copy that {@link #revealBytes()} gave.
     *
     * @param copy the byte array to zero out
     * @throws NullPointerException when {@code copy} is {@code null}
     */
    public static void clear(byte[] copy) {
        Objects.requireNonNull(copy, "copy");
        Arrays.fill(copy, (byte) 0);
    }

    /** What a JSON writer asks for: it is refused, so a secret that is put in a response, a log document or a stored record by mistake stops there and is never written. */
    @JsonValue
    private Object refusedByJson() {
        throw new UnsupportedOperationException("A secret is not written as JSON");
    }

    /** Equal by content, compared in constant time; a destroyed value holds no content and equals only itself. */
    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SecretValue secret)) {
            return false;
        }
        // one lock at a time: holding both would deadlock a.equals(b) against b.equals(a)
        byte[] mine = liveCopyOrNull();
        byte[] theirs = secret.liveCopyOrNull();
        boolean equal = mine != null && theirs != null && MessageDigest.isEqual(mine, theirs);
        if (mine != null) {
            clear(mine);
        }
        if (theirs != null) {
            clear(theirs);
        }
        return equal;
    }

    /** A copy of the bytes for a comparison, or null when the value was destroyed; the caller clears it. */
    private synchronized byte @Nullable [] liveCopyOrNull() {
        return destroyed ? null : bytes.clone();
    }

    /** The length only, so the hash code tells nothing about the bytes. */
    @Override
    public int hashCode() {
        return Integer.hashCode(bytes.length);
    }

    @Override
    public String toString() {
        return "SecretValue[redacted]";
    }
}
