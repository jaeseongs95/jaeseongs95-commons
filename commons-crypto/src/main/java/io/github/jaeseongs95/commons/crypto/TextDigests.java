// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.util.Arrays;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * The digest of a text file that is kept in a repository: the SHA-256 of its bytes with every CRLF line end read as LF, so the digest is the one of the text and not of the
 * line ends that a checkout, an archive or an editor happened to write. A digest recorded from one checkout (a migration script's, a cited span's) is then found again
 * from any other. Only the CR of a CR LF pair is dropped: a lone CR is a character of the text and stays, so a stray one still changes the digest. It is for text (UTF-8), where the
 * bytes 0x0D 0x0A never occur inside another character; a binary file is digested with {@link Digests} as it is.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TextDigests {
    private static final byte CR = '\r';
    private static final byte LF = '\n';

    /** The bytes with each CR LF pair replaced by its LF; the argument is not changed. */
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

    /** The SHA-256 of the text's bytes with LF line ends, in lower-case hex. */
    public static String sha256Hex(byte[] textBytes) {
        return Digests.sha256Hex(withLfLineEnds(textBytes));
    }

    /**
     * The digest a quoted span cites for the file it quotes: {@code sha256:} and {@link #sha256Hex}. The tool that writes the span and the reader that checks it against
     * the installed file both ask here, so a file that a checkout wrote with CRLF line ends is the file that was cited.
     */
    public static String citationDigest(byte[] textBytes) {
        return "sha256:" + sha256Hex(textBytes);
    }
}
