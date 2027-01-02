// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.base.Utf8Boundary;
import io.github.jaeseongs95.commons.files.PathGuards;

/** The paths that a person gives a command, read through the one check of {@link PathGuards}: a refused path is a usage error with the error code of the command. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CliPaths {

    /**
     * The text of a small plain file ({@link PathGuards#readPlainFile}), without a byte order mark.
     *
     * @param path the file
     * @param maxBytes the most bytes the file may hold
     * @param keys what tells one file from another, such as the key of {@code PinnedDirectory} of commons-secure-files
     * @return the text
     * @throws java.nio.charset.CharacterCodingException when the file is not UTF-8
     * @throws IOException when the file is refused or cannot be read
     */
    public static String readText(Path path, int maxBytes, PathGuards.FileKeys keys) throws IOException {
        String text = Utf8Boundary.strict(PathGuards.readPlainFile(path, maxBytes, keys), false).orElseThrow(() -> new MalformedInputException(1));
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /**
     * The absolute, normalized path of a text that a person gave ({@link PathGuards#userPath}).
     *
     * @param raw the text
     * @param code the reason of the refusal
     * @return the path
     * @throws UsageException with {@code code} when the path is refused
     */
    public static Path given(String raw, ErrorKey code) {
        try {
            return PathGuards.userPath(raw).toAbsolutePath();
        } catch (InvalidPathException refused) {
            throw new UsageException(code, refused, raw);
        }
    }
}
