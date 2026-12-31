// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * {@link Files#walkFileTree(Path, FileVisitor)} with one more promise: the entries of a folder are visited in the order of their names ({@link String#compareTo} of the name, UTF-16
 * code units), whatever order the file system lists them in. A file system lists a folder in an order of its own (NTFS in the order of its upper-case table, ext4 by hash, APFS by
 * name). A walk that is bounded (a budget of bytes to hash, a count of entries) spends its bound on the entries in that order. So the same folder was read to a different end on each
 * of them. Here the same folder is read the same way on every platform.
 *
 * <p>The events are those of the JDK's walk with links not followed: {@code preVisitDirectory} (after the folder was opened), then its entries, then {@code postVisitDirectory}; a
 * folder that cannot be opened is one {@code visitFileFailed}, with no pre or post visit. Links of either kind (symbolic links, Windows junctions and other reparse points) are visited
 * as files ({@code visitFile}) and never descended into ({@link PlainFolders#isPlainFolder(BasicFileAttributes)}). An entry whose attributes cannot be read is a {@code visitFileFailed};
 * a listing that fails halfway ends in {@code postVisitDirectory} with the failure, after the entries that were listed before it. The results {@code SKIP_SUBTREE}, {@code SKIP_SIBLINGS}
 * and {@code TERMINATE} mean what they mean to the JDK's walk. The names of one folder are held in memory together, to be put in order, and the folders on the way down are kept on a stack
 * of the walk's own.
 */
public final class SortedWalk {
    private static final Comparator<Path> BY_NAME = Comparator.comparing(entry -> String.valueOf(entry.getFileName()));

    private SortedWalk() {
    }

    /** One folder being walked: its entries in order, and how far the walk of them has come. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class Folder {
        private final Path path;
        private final List<Path> children;
        private final @Nullable IOException listingFailure;
        private int next;
        private boolean skipRest;
    }

    /**
     * Walks the tree at {@code start} (a file or a folder) without following links, and tells {@code visitor} what it meets, the entries of each folder in the order of their names.
     * The walk keeps its own stack of folders, so a tree as deep as the file system allows does not overflow the thread's.
     *
     * @param start the starting file or directory
     * @param visitor the file visitor invoked for each entry
     * @throws IOException when the visitor throws it
     */
    public static void walk(Path start, FileVisitor<? super Path> visitor) throws IOException {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(visitor, "visitor");
        Deque<Folder> open = new ArrayDeque<>();
        if (enter(start, visitor, open) == FileVisitResult.TERMINATE) {
            return;
        }
        while (!open.isEmpty()) {
            Folder top = open.peek();
            if (top.skipRest || top.next >= top.children.size()) {
                open.pop();
                if (visitor.postVisitDirectory(top.path, top.listingFailure) == FileVisitResult.TERMINATE) {
                    return;
                }
                continue;
            }
            FileVisitResult result = enter(top.children.get(top.next++), visitor, open);
            if (result == FileVisitResult.TERMINATE) {
                return;
            }
            if (result == FileVisitResult.SKIP_SIBLINGS) {
                top.skipRest = true;
            }
        }
    }

    /** The I/O failure a listing was cut short by: the iterator wraps it, and the walk reports it as the listing's own failure. */
    private static @Nullable IOException ioFailureOf(DirectoryIteratorException failure) {
        return failure.getCause();
    }

    /**
     * Meets one entry: a file or a failure is the visitor's answer; a folder that was opened and that the visitor lets the walk into is put on {@code open} (answer
     * {@code CONTINUE}), and one it does not is its answer for the entry's siblings ({@code SKIP_SUBTREE} is none).
     */
    private static FileVisitResult enter(Path entry, FileVisitor<? super Path> visitor, Deque<Folder> open) throws IOException {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException failure) {
            return visitor.visitFileFailed(entry, failure);
        }
        if (!PlainFolders.isPlainFolder(attributes)) {
            return visitor.visitFile(entry, attributes);
        }
        DirectoryStream<Path> stream;
        try {
            stream = Files.newDirectoryStream(entry);
        } catch (IOException failure) {
            return visitor.visitFileFailed(entry, failure);
        }
        List<Path> children = new ArrayList<>();
        IOException listingFailure = null;
        FileVisitResult before;
        try {
            before = visitor.preVisitDirectory(entry, attributes);
            if (before == FileVisitResult.CONTINUE) {
                try {
                    for (Path child : stream) {
                        children.add(child);
                    }
                } catch (DirectoryIteratorException failure) {
                    listingFailure = ioFailureOf(failure);
                }
            }
        } catch (IOException | RuntimeException | Error thrown) {
            try {
                stream.close();
            } catch (IOException closeFailure) {
                thrown.addSuppressed(closeFailure);
            }
            throw thrown;
        }
        try {
            stream.close();
        } catch (IOException closeFailure) {
            if (listingFailure == null) {
                listingFailure = closeFailure;
            } else {
                listingFailure.addSuppressed(closeFailure);
            }
        }
        if (before != FileVisitResult.CONTINUE) {
            return before == FileVisitResult.SKIP_SUBTREE ? FileVisitResult.CONTINUE : before;
        }
        children.sort(BY_NAME);
        open.push(new Folder(entry, children, listingFailure));
        return FileVisitResult.CONTINUE;
    }
}
