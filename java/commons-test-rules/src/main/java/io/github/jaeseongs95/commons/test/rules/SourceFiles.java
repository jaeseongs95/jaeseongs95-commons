// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The files that the source rules read. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SourceFiles {

    /**
     * The regular files under each root, or a root that is itself such a file, whose names end with one of the endings, sorted
     * within their root. A root that does not exist is an error.
     */
    static List<Path> under(List<Path> roots, String... endings) {
        return roots.stream().flatMap(root -> under(root, endings).stream()).toList();
    }

    private static List<Path> under(Path root, String... endings) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).filter(file -> Stream.of(endings).anyMatch(file.toString()::endsWith))
                    .sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The files that a rule reads: a rule without a file to read has checked nothing, so that is an error and no success. */
    static List<Path> required(List<Path> files, Object from) {
        if (files.isEmpty()) {
            throw new IllegalArgumentException("no file to check in " + from);
        }
        return files;
    }

    /** As {@link #under(List, String...)} for a rule, which needs at least one file. */
    static List<Path> requiredUnder(Path[] roots, String... endings) {
        return required(under(List.of(roots), endings), Arrays.toString(roots));
    }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The line, counted from one, on which the character at {@code index} of the text stands. */
    static long lineOf(CharSequence text, int index) {
        return text.subSequence(0, index).chars().filter(c -> c == '\n').count() + 1;
    }
}
