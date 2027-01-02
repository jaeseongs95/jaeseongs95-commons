// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.Objects;

/** Removes a folder with everything in it without following a link. */
public final class FolderRemoval {
    private FolderRemoval() {
    }

    /**
     * Deletes {@code path}, and before it what is in it when it is a folder. A symbolic link or a junction is deleted itself, never what it leads to; one that has taken the place of a
     * folder above {@code path} is refused, and nothing is deleted behind it. Nothing happens when there is nothing at {@code path}.
     *
     * <p>Where the file system lets an open folder be used by itself ({@link SecureDirectoryStream}), what is in the folder is removed relative to it and to the folders opened from it, so
     * that an account that still writes somewhere below cannot lead the removal elsewhere by renaming what it owns.
     *
     * <p>Where a file or folder with the DOS read-only attribute is not deleted (Windows), the attribute is cleared, of the entry itself and never of what a link leads to, and the
     * deletion is tried once more. The attribute belongs to the file, so another hard link of the file loses it too.
     *
     * @param path the folder, file or link to remove
     * @throws IOException when something cannot be removed or a folder above is a link
     */
    public static void remove(Path path) throws IOException {
        PathGuards.requireNoLinkAncestors(path);
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            System.getLogger(FolderRemoval.class.getName()).log(System.Logger.Level.TRACE, "Nothing to remove ({0})", missing.getClass().getSimpleName());
            return;
        }
        if (attributes.isDirectory() && !PathGuards.isLinkOrReparse(attributes)) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                if (children instanceof SecureDirectoryStream<Path> held) {
                    requireSameFolder(held, attributes, path);
                    empty(held);
                } else {
                    for (Path child : children) {
                        remove(child);
                    }
                }
            }
        }
        delete(path);
    }

    private static void delete(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (AccessDeniedException refused) {
            DosFileAttributeView view = Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null || !view.readAttributes().isReadOnly()) {
                throw refused;
            }
            view.setReadOnly(false);
            Files.deleteIfExists(path);
        }
    }

    /** That the opened folder is the one that was looked at, not what took its name in between. */
    private static void requireSameFolder(SecureDirectoryStream<Path> opened, BasicFileAttributes expected, Path path) throws IOException {
        Object key = opened.getFileAttributeView(BasicFileAttributeView.class).readAttributes().fileKey();
        if (!Objects.equals(expected.fileKey(), key)) {
            throw new FileSystemException(path.toString(), null, "the folder changed while it was removed");
        }
    }

    /** Deletes what is in the open folder, by names relative to it; a link is deleted itself. */
    private static void empty(SecureDirectoryStream<Path> folder) throws IOException {
        for (Path child : folder) {
            Path name = Objects.requireNonNull(child.getFileName(), "a name in the folder");
            BasicFileAttributes attributes;
            try {
                attributes = folder.getFileAttributeView(name, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).readAttributes();
            } catch (NoSuchFileException gone) {
                System.getLogger(FolderRemoval.class.getName()).log(System.Logger.Level.TRACE, "Already gone ({0})", gone.getClass().getSimpleName());
                continue;
            }
            if (attributes.isDirectory() && !PathGuards.isLinkOrReparse(attributes)) {
                try (SecureDirectoryStream<Path> below = folder.newDirectoryStream(name, LinkOption.NOFOLLOW_LINKS)) {
                    empty(below);
                }
                folder.deleteDirectory(name);
            } else {
                folder.deleteFile(name);
            }
        }
    }
}
