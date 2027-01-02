// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * IDs that are bound to values which are not part of them, such as the principal a session was issued to: {@code id.base64url(tag)}, the tag being the first {@code tagBytes} bytes of
 * HMAC-SHA256 over the ID and the bound values, separated by NUL. A server with the same key recognises an ID it does not remember, and only together with the same values in the same
 * order. The whole text is printable ASCII of at most {@code maxLength} characters.
 */
public final class BoundIdentifiers {
    private static final int MAX_TAG_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final byte[] key;
    private final int tagBytes;
    private final int maxLength;

    /**
     * Creates the identifiers of one key.
     *
     * @param key the HMAC key; not empty. It is copied
     * @param tagBytes the bytes of the tag, 1 to 32
     * @param maxLength the longest text, in characters; at least 1
     * @throws NullPointerException when {@code key} is null
     * @throws IllegalArgumentException when a value is outside its range
     */
    public BoundIdentifiers(byte[] key, int tagBytes, int maxLength) {
        Objects.requireNonNull(key, "key");
        if (key.length == 0) {
            throw new IllegalArgumentException("key must not be empty");
        }
        if (tagBytes < 1 || tagBytes > MAX_TAG_BYTES) {
            throw new IllegalArgumentException("tagBytes must be 1 to " + MAX_TAG_BYTES + ": " + tagBytes);
        }
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be at least 1: " + maxLength);
        }
        this.key = key.clone();
        this.tagBytes = tagBytes;
        this.maxLength = maxLength;
    }

    /**
     * The text of {@code id} bound to {@code bound}.
     *
     * @param id the ID: printable ASCII without spaces, not empty
     * @param bound the values the ID is bound to; none of them holds a NUL
     * @return the ID with its tag
     * @throws NullPointerException when an argument or a bound value is null
     * @throws IllegalArgumentException when the ID is not printable ASCII, a bound value holds a NUL, or the text would be longer than {@code maxLength}
     */
    public String issue(String id, String... bound) {
        Objects.requireNonNull(id, "id");
        if (isUnprintable(id)) {
            throw new IllegalArgumentException("The ID must be printable ASCII without spaces and not empty");
        }
        if (holdsSeparator(bound)) {
            throw new IllegalArgumentException("A bound value must not hold a NUL");
        }
        String text = id + "." + tag(id, bound);
        if (text.length() > maxLength) {
            throw new IllegalArgumentException("The ID would be longer than " + maxLength + " characters: " + text.length());
        }
        return text;
    }

    /**
     * Whether {@code text} was issued with this key for exactly these values. The tags are compared in a time that does not depend on how much of them matches.
     *
     * @param text the text that was presented, or null
     * @param bound the values it must be bound to
     * @return {@code true} only for a text that {@link #issue} writes
     * @throws NullPointerException when {@code bound} or one of its values is null
     */
    public boolean verifies(@Nullable String text, String... bound) {
        if (holdsSeparator(bound) || text == null || text.length() > maxLength || isUnprintable(text)) {
            return false;
        }
        int dot = text.lastIndexOf('.');
        if (dot < 1) {
            return false;
        }
        String expected = tag(text.substring(0, dot), bound);
        return MessageDigest.isEqual(Digests.textBytes(expected), Digests.textBytes(text.substring(dot + 1)));
    }

    private String tag(String id, String[] bound) {
        String message = bound.length == 0 ? id : id + "\0" + String.join("\0", bound);
        return ENCODER.encodeToString(Arrays.copyOf(Digests.hmacSha256(key, Digests.textBytes(message)), tagBytes));
    }

    private static boolean holdsSeparator(String[] bound) {
        boolean held = false;
        for (String value : Objects.requireNonNull(bound, "bound")) {
            held |= Objects.requireNonNull(value, "bound value").indexOf('\0') >= 0;
        }
        return held;
    }

    /** Whether the text is empty or holds a character that is not printable ASCII, a space counting as none. */
    private static boolean isUnprintable(String text) {
        return text.isEmpty() || text.chars().anyMatch(character -> character <= ' ' || character > '~');
    }
}
