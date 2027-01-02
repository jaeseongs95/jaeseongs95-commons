// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/** The files that the source rules read. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SourceFiles {

    /**
     * The regular files under the root, or the root that is itself such a file, whose names end with one of the endings, sorted.
     * A folder with a skipped name is never entered (one that is the root is): a build or a test run that goes on at the same time
     * makes and deletes files in such folders, and a walk that entered one would fail on a file that has gone. A file with a
     * skipped name is left out too. Links to folders are not followed.
     *
     * @param root           the folder, or one file
     * @param skippedFolders the names of the folders that are not entered
     * @param endings        the endings of the names that are wanted; none for every file
     * @return the files
     * @throws UncheckedIOException when the root does not exist or a folder cannot be read
     */
    public static List<Path> under(Path root, Set<String> skippedFolders, String... endings) {
        List<Path> found = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    return !directory.equals(root) && skippedFolders.contains(String.valueOf(directory.getFileName()))
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (!skippedFolders.contains(String.valueOf(file.getFileName())) && Files.isRegularFile(file)
                            && (endings.length == 0 || Stream.of(endings).anyMatch(file.toString()::endsWith))) {
                        found.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return found.stream().sorted().toList();
    }

    /** As {@link #under(Path, Set, String...)} for each root in turn, with no folder skipped. */
    static List<Path> under(List<Path> roots, String... endings) {
        return roots.stream().flatMap(root -> under(root, Set.of(), endings).stream()).toList();
    }

    /** The files that a rule reads: a rule without a file to read has checked nothing, so that is an error and no success. */
    static List<Path> required(List<Path> files, Object from) {
        if (files.isEmpty()) {
            throw new IllegalArgumentException("no file to check in " + from);
        }
        return files;
    }

    /** The Java files that {@link #under(List, String...)} finds, for a rule, which needs at least one file. */
    static List<Path> requiredJavaUnder(Path[] roots) {
        return required(under(List.of(roots), ".java"), Arrays.toString(roots));
    }

    /** The deepest folder that holds every root (the folder of a root that is a file), or {@code null} when there is none. */
    static @Nullable Path commonFolder(Path[] roots) {
        @Nullable Path common = null;
        for (int i = 0; i < roots.length; i++) {
            Path root = roots[i].toAbsolutePath().normalize();
            Path folder = Files.isDirectory(root) ? root : Objects.requireNonNull(root.getParent(), "the folder of a file");
            if (i == 0) {
                common = folder;
            }
            while (common != null && !folder.startsWith(common)) {
                common = common.getParent();
            }
        }
        return common;
    }

    /** The path of the file below {@code base}, with {@code /} on every system; the whole path without a base. */
    static String key(@Nullable Path base, Path file) {
        Path absolute = file.toAbsolutePath().normalize();
        Path below = base == null ? absolute : base.relativize(absolute);
        return below.toString().replace(below.getFileSystem().getSeparator(), "/");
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
