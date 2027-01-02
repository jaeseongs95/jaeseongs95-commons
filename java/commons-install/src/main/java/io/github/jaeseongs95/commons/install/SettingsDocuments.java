// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Utf8Boundary;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * Adds one key to a YAML settings file of the owner of a computer without touching what is in it: the key is a document of its own after what is there, so blank or null keys,
 * flow mappings and document end markers above it stay as valid as they were.
 */
public final class SettingsDocuments {

    private static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]*");

    /** The settings file changed between its reading and its replacement, so it was not replaced; {@link #getFile()} names it. */
    public static final class ConcurrentEditException extends FileSystemException {
        @Serial
        private static final long serialVersionUID = 1L;

        private ConcurrentEditException(Path file) {
            super(file.toString(), null, "changed while the setting was added; nothing was written");
        }
    }

    private SettingsDocuments() {
    }

    /**
     * Returns the text of a settings file with {@code key} added.
     *
     * @param existing the text of the file, or {@code null} when there is none
     * @param newFileHeader the comment, without {@code #}, that a new file starts with
     * @param comment the comment, without {@code #}, above the key
     * @param key the key
     * @param value its value, written as a quoted text
     * @return the new text
     * @throws IllegalArgumentException when a comment has a line break, the key is no plain key or the value has a line break or another control character
     */
    public static String appended(@Nullable String existing, String newFileHeader, String comment, String key, String value) {
        requireLine(newFileHeader, "newFileHeader");
        requireLine(comment, "comment");
        requireLine(value, "value");
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Not a plain settings key: " + key);
        }
        String added = "# " + comment + "\n" + key + ": '" + value.replace("'", "''") + "'\n";
        if (existing == null) {
            return "# " + newFileHeader + "\n" + added;
        }
        String separator = existing.isEmpty() || existing.endsWith("\n") ? "" : "\n";
        return existing + separator + (existing.isBlank() ? "" : "---\n") + added;
    }

    /**
     * Adds {@code key} to the settings file {@code yaml}, which is made when it is not there. The folder has to be there, and it, the folders above it and the file are
     * plain.
     *
     * <p>The file is looked at once more after the new content is written and before it takes the name: an edit made meanwhile is refused, and stays. An editor takes no
     * lock, so an edit made between that look and the rename is lost; nothing can close that moment.
     *
     * @param yaml the file
     * @param newFileHeader as for {@link #appended}
     * @param comment as for {@link #appended}
     * @param key as for {@link #appended}
     * @param value as for {@link #appended}
     * @param maxBytes the largest file that is read
     * @param file who may use the new file
     * @throws ConcurrentEditException when the file changed, came or went while the setting was added
     * @throws IOException when the file or its folder is not plain, is too large, is no UTF-8 or cannot be written; it is then as it was
     */
    public static void append(Path yaml, String newFileHeader, String comment, String key, String value, int maxBytes, NewFile file) throws IOException {
        Objects.requireNonNull(file, "file");
        Path given = yaml.toAbsolutePath();
        Path normalized = given.normalize();
        Path parent = normalized.getParent();
        if (parent == null || given.getParent() == null) {
            throw new IOException("Refused a settings path without a parent directory");
        }
        try {
            // the folders as given, before a parent reference is dropped: a link followed by one is seen
            PathGuards.requirePlainDirectories(given.getParent(), true);
        } catch (IOException refused) {
            throw new IOException("Refused missing or unsafe settings directory or ancestor: " + refused.getMessage(), refused);
        }
        byte[] before = read(normalized, maxBytes);
        String existing = before == null ? null : Utf8Boundary.strict(before, false)
                .orElseThrow(() -> new IOException("The settings file is not valid UTF-8: " + normalized));
        byte[] content = appended(existing, newFileHeader, comment, key, value).getBytes(StandardCharsets.UTF_8);
        // a file that was not there must still not be there when the new one takes the name
        NewFile published = before == null ? file.over(AtomicFiles.Existing.NOTHING) : file;
        try (PinnedDirectory folder = PinnedDirectory.open(parent)) {
            folder.writeAtomic(String.valueOf(normalized.getFileName()), published, out -> {
                out.write(content);
                if (!Arrays.equals(before, read(normalized, maxBytes))) {
                    throw new ConcurrentEditException(normalized);
                }
            });
        } catch (FileAlreadyExistsException appeared) {
            if (before != null) {
                throw appeared;
            }
            ConcurrentEditException changed = new ConcurrentEditException(normalized);
            changed.initCause(appeared);
            throw changed;
        }
    }

    private static byte @Nullable [] read(Path file, int maxBytes) throws IOException {
        try {
            return PathGuards.readPlainIfPresent(file).isPresent() ? PathGuards.readPlainFile(file, maxBytes, PinnedDirectory::fileKey) : null;
        } catch (IOException refused) {
            throw new IOException("Refused unsafe settings file, oversized or not a plain file: " + refused.getMessage(), refused);
        }
    }

    private static void requireLine(String text, String name) {
        if (Objects.requireNonNull(text, name).chars().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
            throw new IllegalArgumentException(name + " holds a line break or another control character");
        }
    }
}
