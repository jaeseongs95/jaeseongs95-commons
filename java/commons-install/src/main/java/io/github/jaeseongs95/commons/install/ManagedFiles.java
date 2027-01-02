// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.files.FreeSpace;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.securefiles.ProtectedCopy;

/**
 * Writes the files that a program manages on a computer. Each file is a new file in the pinned folder of the target that takes the name of the target when it is complete
 * ({@link PinnedDirectory#writeAtomic}), so a reader never sees half a file and a failed write leaves the previous file as it was. Folders that are missing are made.
 */
public final class ManagedFiles {

    /** What happened to the backup of a file that the program did not write and that is replaced. */
    public enum Backup {
        /** The backup was made now: a copy of the file, as protected as the file. */
        MADE,
        /** The backup was there already with the same bytes as the file, so it is left as it is. */
        KEPT
    }

    /** What a link in the way of a target, or of the source of a copy, means. */
    public enum Links {
        /** A folder may be reached through a link (another disk): the link is followed once, and what it led to stays the folder. */
        FOLLOW_ONCE,
        /** A link anywhere above is refused. */
        REFUSE
    }

    /**
     * The backup of a file that the program did not write is there and holds other bytes than the file: neither is changed. {@link #getFile()} is the file and
     * {@link #getOtherFile()} the backup.
     */
    public static final class BackupDiffersException extends FileSystemException {
        @Serial
        private static final long serialVersionUID = 1L;

        private BackupDiffersException(Path file, Path backup) {
            super(file.toString(), backup.toString(), "the backup holds other bytes than the file");
        }
    }

    private final Predicate<String> renderedByUs;
    private final String backupSuffix;
    private final int maxRecognizedBytes;

    /**
     * Makes the writer of one program.
     *
     * @param renderedByUs whether a text is one that the program wrote itself, told by a mark in it; the bytes are decoded as ISO-8859-1, so the mark is ASCII
     * @param backupSuffix what follows the name of a file in the name of its backup, such as {@code .backup}
     * @param maxRecognizedBytes the largest file that the program writes; a larger one is not looked into and counts as foreign
     * @throws IllegalArgumentException when the suffix is blank or holds a separator, or the limit is negative
     */
    public ManagedFiles(Predicate<String> renderedByUs, String backupSuffix, int maxRecognizedBytes) {
        this.renderedByUs = Objects.requireNonNull(renderedByUs, "renderedByUs");
        this.backupSuffix = Objects.requireNonNull(backupSuffix, "backupSuffix");
        if (backupSuffix.isBlank() || backupSuffix.indexOf('/') >= 0 || backupSuffix.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("The backup suffix is blank or holds a separator");
        }
        if (maxRecognizedBytes < 0) {
            throw new IllegalArgumentException("maxRecognizedBytes must not be negative");
        }
        this.maxRecognizedBytes = maxRecognizedBytes;
    }

    /**
     * Writes {@code content} as {@code target}. A plain file there that the program did not write is first copied to its backup; the target is replaced only after that, so
     * at every moment the previous bytes are at the target or whole in the backup as well.
     *
     * @param target the file
     * @param content its bytes
     * @param file who may use the new file and what it may replace
     * @param links what a link above the target means
     * @param backups told the backup of a foreign file before the target is replaced, and whether this call made it
     * @throws BackupDiffersException when the backup is there with other bytes
     * @throws IOException when the file cannot be written; the target is then as it was
     */
    public void write(Path target, byte[] content, NewFile file, Links links, BiConsumer<Path, Backup> backups) throws IOException {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(backups, "backups");
        String name = nameOf(target);
        try (PinnedDirectory folder = pin(target, links)) {
            keepForeign(folder, target, name, backups);
            folder.writeAtomic(name, file, out -> out.write(content));
        }
    }

    /**
     * Replaces {@code target} by a copy of {@code source}, which is not held in memory. No backup is made: this is for programs and libraries, which are only the program's.
     *
     * @param source a plain file
     * @param target the file
     * @param file who may use the new file and what it may replace
     * @param links what a link means, above the target and above or at the source
     * @throws FileSystemException when the volume of the target has less room than the source, or the source grows or shrinks while it is copied
     * @throws IOException when the file cannot be copied; the target is then as it was
     */
    public void copy(Path source, Path target, NewFile file, Links links) throws IOException {
        copy(source, target, file, links, FreeSpace.OF_THE_VOLUME);
    }

    /** As {@link #copy(Path, Path, NewFile, Links)}, with the room of the volume given, for a test. */
    void copy(Path source, Path target, NewFile file, Links links, FreeSpace.Usable room) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(links, "links");
        Path from = links == Links.FOLLOW_ONCE ? source.toRealPath() : source.toAbsolutePath();
        Path fromFolder = from.getParent();
        if (fromFolder == null) {
            throw new FileSystemException(source.toString(), null, "a root is no file to copy");
        }
        String sourceName = nameOf(from);
        String name = nameOf(target);
        try (PinnedDirectory in = PinnedDirectory.open(fromFolder); PinnedDirectory folder = pin(target, links)) {
            long size = Files.readAttributes(from, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).size();
            FreeSpace.require(folder.path(), size, room);
            folder.writeAtomic(name, file, out -> in.copySizedTo(sourceName, out));
        }
    }

    private static String nameOf(Path path) throws FileSystemException {
        Path name = path.toAbsolutePath().getFileName();
        if (name == null) {
            throw new FileSystemException(path.toString(), null, "a root is no file");
        }
        return name.toString();
    }

    private static PinnedDirectory pin(Path target, Links links) throws IOException {
        Path folder = Objects.requireNonNull(target.toAbsolutePath().getParent(), "the folder of the target");
        boolean refuse = Objects.requireNonNull(links, "links") == Links.REFUSE;
        if (refuse) {
            PathGuards.requirePlainDirectories(folder, false);
        }
        // a link to a folder is a folder that is there
        if (!Files.isDirectory(folder)) {
            Files.createDirectories(folder);
        }
        return PinnedDirectory.open(refuse ? folder : folder.toRealPath());
    }

    private void keepForeign(PinnedDirectory folder, Path target, String name, BiConsumer<Path, Backup> backups) throws IOException {
        if (!folder.isRegularFile(name) || isOurs(folder, name)) {
            return;
        }
        String backupName = name + backupSuffix;
        Path backup = target.resolveSibling(backupName);
        Path kept = folder.path().resolve(backupName);
        Backup how;
        if (Files.exists(kept, LinkOption.NOFOLLOW_LINKS)) {
            if (!folder.isRegularFile(backupName) || !digest(folder, name).equals(digest(folder, backupName))) {
                throw new BackupDiffersException(target, backup);
            }
            how = Backup.KEPT;
        } else {
            ProtectedCopy.copy(folder.path().resolve(name), kept);
            how = Backup.MADE;
        }
        backups.accept(backup, how);
    }

    private boolean isOurs(PinnedDirectory folder, String name) throws IOException {
        if (Files.size(folder.path().resolve(name)) > maxRecognizedBytes) {
            return false;
        }
        // an ASCII mark is found by a one-byte decoding in any text, and the decoding never fails on a file of another encoding
        return renderedByUs.test(new String(folder.readAllBytes(name, maxRecognizedBytes), StandardCharsets.ISO_8859_1));
    }

    private static String digest(PinnedDirectory folder, String name) throws IOException {
        return Digests.stream(out -> folder.copySizedTo(name, out));
    }
}
