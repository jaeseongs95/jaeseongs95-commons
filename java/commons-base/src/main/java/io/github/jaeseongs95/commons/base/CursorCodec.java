// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The text of a position in a list, such as the sort key and the id of the last row of a page: base64url (without padding) of the UTF-8 of the fields parted by line feeds,
 * a dot, and the first eight hex digits of the SHA-256 of that text. The text is opaque to a reader and any damage to it is detected. The checksum is no signature: a
 * cursor is made by hand as easily as by this class, so it must hold no more than a position, which its reader could give itself.
 */
public final class CursorCodec {
    private static final int CHECKSUM_DIGITS = 8;

    private CursorCodec() {
    }

    /**
     * The cursor of the fields.
     *
     * @param fields the fields, at least one, each may be empty
     * @return the cursor
     * @throws NullPointerException when {@code fields} or a field is {@code null}
     * @throws IllegalArgumentException when there is no field, or a field holds a line feed or half of a surrogate pair that stands alone, which UTF-8 cannot carry
     */
    public static String encode(String... fields) {
        if (fields.length == 0) {
            throw new IllegalArgumentException("a cursor has at least one field");
        }
        for (String field : fields) {
            Objects.requireNonNull(field, "field");
            if (field.indexOf('\n') >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(field)) {
                throw new IllegalArgumentException("a field of a cursor holds no line feed and no unpaired surrogate");
            }
        }
        String payload = String.join("\n", fields);
        return encoded(payload.getBytes(StandardCharsets.UTF_8)) + "." + checksum(payload);
    }

    /**
     * The fields of a cursor.
     *
     * @param token the cursor, as it arrived
     * @param count the number of fields it must have
     * @return the fields, empty when the text is not a cursor of {@code count} fields exactly as {@link #encode} writes one
     * @throws NullPointerException when {@code token} is {@code null}
     * @throws IllegalArgumentException when {@code count} is less than 1
     */
    public static Optional<List<String>> decode(String token, int count) {
        Objects.requireNonNull(token, "token");
        if (count < 1) {
            throw new IllegalArgumentException("count must be positive: " + count);
        }
        int dot = token.lastIndexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        String body = token.substring(0, dot);
        String payload;
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(body);
            // one text for one position: padding and unused bits that the decoder would pass are damage
            if (!encoded(bytes).equals(body)) {
                return Optional.empty();
            }
            // a new decoder reports a malformed byte, where a String would put U+FFFD in its place
            payload = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IllegalArgumentException | CharacterCodingException damaged) {
            return Optional.empty();
        }
        if (!checksum(payload).equals(token.substring(dot + 1))) {
            return Optional.empty();
        }
        List<String> fields = List.of(payload.split("\n", -1));
        return fields.size() == count ? Optional.of(fields) : Optional.empty();
    }

    private static String encoded(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String checksum(String payload) {
        return Digests.sha256Hex(payload).substring(0, CHECKSUM_DIGITS);
    }
}
