// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The checksum list that {@code sha256sum} writes ({@code SHA256SUMS}): one line per file, its digest and its name. This reads it strictly, as a list that says which content may
 * be installed: a name is one plain ASCII file name, no file is named twice, and a line ends with a line feed alone or after a carriage return. Whether the list itself is to be
 * trusted (its signature) is the caller's question.
 */
public final class ChecksumManifest {
    private static final Pattern DIGEST = Pattern.compile("[0-9a-fA-F]{64}");

    /** The end of a line: a line feed, also after a carriage return, or the end of the text. */
    private static final Pattern LINE_END = Pattern.compile("\\r?(?:\\n|\\z)");

    /** A comment holds none of the characters that another reader takes for the end of a line, so that none sees an entry in it. */
    private static final Pattern BLANK_OR_COMMENT = Pattern.compile("[ \\t]*(?:#\\V*)?");
    private static final Pattern ENTRY = Pattern.compile("[ \\t]*([0-9a-fA-F]{64})[ \\t]+\\*?([A-Za-z0-9._-]+)[ \\t]*");

    private ChecksumManifest() {
    }

    /**
     * Reads a list. Blank lines and lines that start with {@code #} are skipped.
     *
     * @param text the list
     * @return each name with its digest in lower case; unmodifiable
     * @throws IllegalArgumentException when a line has another form, names no plain file ({@code .}, {@code ..}, a trailing dot, a device name of Windows), or names a file that an
     *         earlier line named (also in another case, which is the same file on a file system that ignores case)
     */
    public static Map<String, String> parse(String text) {
        Objects.requireNonNull(text, "text");
        Map<String, String> digests = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (String line : LINE_END.split(text)) {
            if (BLANK_OR_COMMENT.matcher(line).matches()) {
                continue;
            }
            Matcher matcher = ENTRY.matcher(line);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("malformed line in SHA256SUMS manifest");
            }
            String name = plainName(matcher.group(2));
            if (!seen.add(name.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("duplicate entry in SHA256SUMS manifest: " + name);
            }
            digests.put(name, matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return Map.copyOf(digests);
    }

    /** The entry pattern has left ASCII letters, digits, dots, underscores and hyphens; what of these is still no plain file name (a trailing dot, so {@code .} and {@code ..} too) is refused here. */
    private static String plainName(String name) {
        if (name.endsWith(".") || FileNames.isReservedSegment(name)) {
            throw new IllegalArgumentException("malformed line in SHA256SUMS manifest");
        }
        return name;
    }

    /**
     * Checks in constant time that {@code actualHex}, the digest computed of the content of {@code fileName}, is {@code expectedHex}. The case of the expected digest does not matter.
     *
     * @param fileName the name to say in the failure
     * @param actualHex the computed SHA-256 digest in lower-case hex
     * @param expectedHex the digest the list names, or {@code null} when it names none
     * @throws ChecksumMismatchException when the digest is another one
     * @throws IOException when the expected digest is missing or is not 64 hex digits
     */
    public static void verifyDigest(String fileName, String actualHex, @Nullable String expectedHex) throws IOException {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(actualHex, "actualHex");
        if (expectedHex == null || !DIGEST.matcher(expectedHex).matches()) {
            throw new IOException("expected SHA-256 digest is missing or malformed");
        }
        byte[] expected = expectedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actualHex.getBytes(StandardCharsets.UTF_8))) {
            throw new ChecksumMismatchException("SHA-256 checksum mismatch for " + fileName);
        }
    }
}
