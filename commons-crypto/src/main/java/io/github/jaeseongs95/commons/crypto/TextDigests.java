// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.util.Arrays;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * The digest of a text file that is kept in a repository: the SHA-256 of its bytes with every CRLF line end read as LF, so the digest is the one of the text and not of the
 * line ends that a checkout, an archive or an editor happened to write. A digest recorded from one checkout (a migration script's, a cited span's) is then found again
 * from any other. Only the CR of a CR LF pair is dropped: a lone CR is a character of the text and stays, so a stray one still changes the digest. It is for text (UTF-8), where the
 * bytes 0x0D 0x0A never occur inside another character; a binary file is digested with {@link Digests} as it is.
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
     */
    public static byte[] withLfLineEnds(byte[] bytes) {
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
     */
    public static String sha256Hex(byte[] textBytes) {
        return Digests.sha256Hex(withLfLineEnds(textBytes));
    }

    /**
     * Computes the citation digest ({@code sha256:} followed by {@link #sha256Hex}) for a quoted text file.
     *
     * @param textBytes the UTF-8 text bytes
     * @return the {@code sha256:}-prefixed LF-normalized digest
     */
    public static String citationDigest(byte[] textBytes) {
        return "sha256:" + sha256Hex(textBytes);
    }
}
