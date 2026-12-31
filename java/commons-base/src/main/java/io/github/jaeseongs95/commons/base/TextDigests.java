// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Arrays;
import java.util.Objects;

/**
 * The digest of UTF-8 text whose CRLF line ends should not change its checksum: the SHA-256 of its bytes with every CRLF line end read as LF, so the digest
 * reflects the text rather than the line endings written by a checkout, archive or editor. Only the CR of a CR LF pair is dropped; a lone CR is kept as part
 * of the text. For binary inputs, use {@link Digests} directly.
 */
public final class TextDigests {
    private static final byte CR = '\r';
    private static final byte LF = '\n';

    private TextDigests() {
    }

    /**
     * Returns a copy of {@code bytes} with each CR LF pair replaced by LF; the argument is not modified.
     *
     * @param bytes the UTF-8 text bytes to normalize
     * @return a new byte array with CRLF line endings normalized to LF
     * @throws NullPointerException when {@code bytes} is {@code null}
     */
    public static byte[] withLfLineEnds(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        byte[] out = new byte[bytes.length];
        int length = 0;
        for (int index = 0; index < bytes.length; index++) {
            if (bytes[index] == CR && index + 1 < bytes.length && bytes[index + 1] == LF) {
                continue;
            }
            out[length++] = bytes[index];
        }
        return length == out.length ? out : Arrays.copyOf(out, length);
    }

    /**
     * Computes the lower-case hex SHA-256 digest of {@code textBytes} after normalizing CRLF line endings to LF.
     *
     * @param textBytes the UTF-8 text bytes
     * @return the lower-case hexadecimal SHA-256 digest
     * @throws NullPointerException when {@code textBytes} is {@code null}
     */
    public static String sha256Hex(byte[] textBytes) {
        Objects.requireNonNull(textBytes, "textBytes");
        return Digests.sha256Hex(withLfLineEnds(textBytes));
    }
}
