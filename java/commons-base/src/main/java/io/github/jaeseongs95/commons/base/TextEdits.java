// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Edits of a UTF-8 text file, made as edits of its bytes, so that the file is not decoded to write it: every byte outside an edit stays, with the line breaks, the byte order mark
 * and all other content of the file. The places are found in the decoded text ({@link Edit}), turned into places of bytes ({@link #inBytes}) and made ({@link #apply}).
 */
public final class TextEdits {

    private TextEdits() {
    }

    /**
     * Puts {@code text} in the place of the characters from {@code start} to before {@code end} of a text.
     *
     * @param start the index of the first character replaced
     * @param end the index after the last character replaced; {@code start} for an insertion
     * @param text what comes in their place; empty for a removal
     */
    public record Edit(int start, int end, String text) {
    }

    /**
     * Puts {@code text}, in UTF-8, in the place of the bytes from {@code start} to before {@code end} of a content.
     *
     * @param start the offset of the first byte replaced
     * @param end the offset after the last byte replaced; {@code start} for an insertion
     * @param text what comes in their place; empty for a removal
     */
    public record ByteEdit(int start, int end, String text) {
    }

    /**
     * The first line break of {@code text}, which new lines of the text take over.
     *
     * @param text the text
     * @return its first {@code \n}, {@code \r\n} or {@code \r}; {@code \n} when it has none
     */
    public static String lineBreakOf(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                return "\n";
            }
            if (text.charAt(i) == '\r') {
                return text.startsWith("\r\n", i) ? "\r\n" : "\r";
            }
        }
        return "\n";
    }

    /**
     * The edits of {@code text} as edits of its UTF-8 bytes, in the order of their places; those of one place keep the order they have here. A removal that leaves nothing but blanks
     * in its line takes the blanks after it, the line break and the indentation of the next line with it.
     *
     * @param text the text the edits are places of, as the content of the file decodes
     * @param edits the edits
     * @return the edits of the bytes of {@code text}
     * @throws IllegalArgumentException when an edit lies outside the text, ends before it starts, splits a surrogate pair, or overlaps another one
     */
    public static List<ByteEdit> inBytes(String text, List<Edit> edits) {
        Objects.requireNonNull(text, "text");
        List<ByteEdit> found = new ArrayList<>(edits.size());
        int known = 0;
        int bytes = 0;
        for (Edit edit : edits.stream().map(edit -> withoutEmptyLine(text, edit)).sorted(Comparator.comparingInt(Edit::start)).toList()) {
            if (edit.start() < known) {
                throw new IllegalArgumentException("two edits overlap at " + edit.start());
            }
            bytes += length(text, known, edit.start());
            int end = bytes + length(text, edit.start(), edit.end());
            found.add(new ByteEdit(bytes, end, edit.text()));
            known = edit.end();
            bytes = end;
        }
        return List.copyOf(found);
    }

    private static int length(String text, int start, int end) {
        return text.substring(start, end).getBytes(StandardCharsets.UTF_8).length;
    }

    private static Edit withoutEmptyLine(String text, Edit edit) {
        if (edit.start() < 0 || edit.end() < edit.start() || edit.end() > text.length()) {
            throw new IllegalArgumentException("an edit lies outside the text");
        }
        if (splitsPair(text, edit.start()) || splitsPair(text, edit.end())) {
            throw new IllegalArgumentException("an edit splits a character");
        }
        int before = edit.start();
        while (before > 0 && isBlank(text.charAt(before - 1))) {
            before--;
        }
        int after = edit.end();
        while (after < text.length() && isBlank(text.charAt(after))) {
            after++;
        }
        if (!edit.text().isEmpty() || before > 0 && isInLine(text.charAt(before - 1)) || after == text.length()
                || isInLine(text.charAt(after))) {
            return edit;
        }
        after += text.startsWith("\r\n", after) ? 2 : 1;
        while (after < text.length() && isBlank(text.charAt(after))) {
            after++;
        }
        return new Edit(edit.start(), after, "");
    }

    private static boolean splitsPair(String text, int index) {
        return index > 0 && index < text.length() && Character.isSurrogatePair(text.charAt(index - 1), text.charAt(index));
    }

    private static boolean isBlank(char c) {
        return c == ' ' || c == '\t';
    }

    private static boolean isInLine(char c) {
        return c != '\n' && c != '\r';
    }

    /**
     * The content with {@code edits} made.
     *
     * @param content the bytes of the file; not changed
     * @param edits the edits in the order of their places, as {@link #inBytes} gives them
     * @return the new content
     * @throws IllegalArgumentException when an edit lies outside the content or starts before the end of the one before it
     */
    public static byte[] apply(byte[] content, List<ByteEdit> edits) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(content.length);
        int copied = 0;
        for (ByteEdit edit : edits) {
            if (edit.start() < copied || edit.end() < edit.start() || edit.end() > content.length) {
                throw new IllegalArgumentException("an edit lies outside the file");
            }
            out.write(content, copied, edit.start() - copied);
            out.writeBytes(edit.text().getBytes(StandardCharsets.UTF_8));
            copied = edit.end();
        }
        out.write(content, copied, content.length - copied);
        return out.toByteArray();
    }
}
