// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FolderRemoval;
import io.github.jaeseongs95.commons.files.FreeSpace;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PosixAccess;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.securefiles.PrivateTemp;

/**
 * The files as they were before a run that changes them: a copy of each one that is there, in a folder that is private to its owner, and the names of those that are not. A run
 * that fails puts them back with {@link #restore}. A restore that does not get every file back keeps the folder, so the copies are not lost.
 */
public final class FileSnapshot implements AutoCloseable {

    /** How a file is copied into the snapshot and back, for example with {@link ManagedFiles} and a refusal of links. */
    @FunctionalInterface
    public interface Copier {

        /**
         * Replaces {@code target} by a copy of {@code source}; the target stays as it was when this fails.
         *
         * @param source the file
         * @param target the copy
         * @param file who may use the copy
         * @throws IOException when it cannot be copied
         */
        void copy(Path source, Path target, NewFile file) throws IOException;
    }

    /**
     * A file that could not be put back.
     *
     * @param file the file
     * @param cause what stopped it
     */
    public record Failure(Path file, Exception cause) {
    }

    /**
     * A file of a {@link Pinned} snapshot.
     *
     * @param name its name in the folder
     * @param required whether it has to be there when the snapshot is taken
     * @param restoredMode the mode it is given when it is put back
     */
    public record Item(String name, boolean required, PinnedDirectory.NewFileMode restoredMode) {

        /**
         * Checks the name.
         *
         * @throws java.nio.file.InvalidPathException when it is no name of a file in a folder
         */
        public Item {
            PinnedDirectory.requireChildName(name);
            Objects.requireNonNull(restoredMode, "restoredMode");
        }
    }

    private record Saved(Path target, Path copy, PosixAccess.@Nullable State access) {
    }

    private final Copier copier;
    private final @Nullable Path folder;
    private final List<Saved> saved;
    private final List<Path> absent;
    private boolean incomplete;

    private FileSnapshot(Copier copier, @Nullable Path folder, List<Saved> saved, List<Path> absent) {
        this.copier = copier;
        this.folder = folder;
        this.saved = saved;
        this.absent = absent;
    }

    /**
     * Copies the files of {@code tracked} that are there into a new folder in {@code backupParent}, which is made only when there is something to copy.
     *
     * @param tracked the files that the run may change, in the reverse of the order in which they are put back
     * @param backupParent an existing plain folder
     * @param prefix the start of the name of the folder of the copies
     * @param copier how a file is copied
     * @return the snapshot
     * @throws IOException when a file is no plain file, the volume has no room for the copies or a copy fails; no folder is left then
     */
    public static FileSnapshot capture(List<Path> tracked, Path backupParent, String prefix, Copier copier) throws IOException {
        return capture(tracked, backupParent, prefix, copier, FreeSpace.OF_THE_VOLUME);
    }

    /** As {@link #capture(List, Path, String, Copier)}, with the room of the volume given, for a test. */
    static FileSnapshot capture(List<Path> tracked, Path backupParent, String prefix, Copier copier, FreeSpace.Usable room) throws IOException {
        Objects.requireNonNull(copier, "copier");
        Objects.requireNonNull(prefix, "prefix");
        List<Path> present = new ArrayList<>();
        List<Path> absent = new ArrayList<>();
        long needed = 0;
        for (Path target : tracked) {
            Optional<BasicFileAttributes> attributes = PathGuards.readPlainIfPresent(target);
            if (attributes.isEmpty()) {
                absent.add(target);
            } else if (attributes.orElseThrow().isRegularFile()) {
                present.add(target);
                needed += attributes.orElseThrow().size();
            } else {
                throw new FileSystemException(target.toString(), null, "not a plain file");
            }
        }
        if (present.isEmpty()) {
            return new FileSnapshot(copier, null, List.of(), List.copyOf(absent));
        }
        FreeSpace.require(backupParent, needed, room);
        Path folder = PrivateTemp.directory(backupParent, prefix);
        try {
            List<Saved> saved = new ArrayList<>();
            for (Path target : present) {
                Path copy = folder.resolve("entry-" + saved.size() + ".bak");
                PosixAccess.State access = FileKind.of(target).orElse(null) == FileKind.POSIX ? PosixAccess.read(target) : null;
                copier.copy(target, copy, NewFile.of(PinnedDirectory.NewFileMode.PRIVATE));
                saved.add(new Saved(target, copy, access));
            }
            return new FileSnapshot(copier, folder, List.copyOf(saved), List.copyOf(absent));
        } catch (IOException | RuntimeException failure) {
            try {
                FolderRemoval.remove(folder);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Removes the files that were not there and puts back the others, the last tracked one first. Every file is tried, whatever happens to the ones before it.
     *
     * @return what could not be put back; empty when everything is as it was
     */
    public List<Failure> restore() {
        // until every file is back, also when something ends this method on the way, the copies are kept
        incomplete = true;
        List<Failure> failures = new ArrayList<>();
        for (Path created : absent.reversed()) {
            try {
                delete(created);
            } catch (IOException | RuntimeException failure) {
                failures.add(new Failure(created, failure));
            }
        }
        for (Saved entry : saved.reversed()) {
            try {
                PosixAccess.State access = entry.access();
                copier.copy(entry.copy(), entry.target(),
                        access == null ? NewFile.of(PinnedDirectory.NewFileMode.WORLD_READABLE) : NewFile.like(access));
            } catch (IOException | RuntimeException failure) {
                failures.add(new Failure(entry.target(), failure));
            }
        }
        incomplete = !failures.isEmpty();
        return List.copyOf(failures);
    }

    /**
     * Returns the folder of the copies when {@link #restore} could not put everything back, so that the owner of the computer can be told where they are.
     *
     * @return the folder that {@link #close} keeps, or empty
     */
    public Optional<Path> keptAt() {
        return incomplete ? Optional.ofNullable(folder) : Optional.empty();
    }

    /**
     * Removes the folder of the copies, unless a restore did not put everything back.
     *
     * @throws IOException when the folder cannot be removed
     */
    @Override
    public void close() throws IOException {
        if (!incomplete && folder != null) {
            FolderRemoval.remove(folder);
        }
    }

    private static void delete(Path target) throws IOException {
        Path absolute = target.toAbsolutePath();
        Path parent = absolute.getParent();
        Path name = absolute.getFileName();
        if (parent == null || name == null || !Files.isDirectory(parent)) {
            return;
        }
        try (PinnedDirectory pinned = PinnedDirectory.open(parent)) {
            pinned.deleteIfExists(name.toString());
        }
    }

    /**
     * Saves files of a pinned folder, each with the SHA-256 of its bytes, into a folder directly in it.
     *
     * @param folder the folder of the files
     * @param backupDir an existing folder directly in it, private to whom may read the copies; it is never removed here
     * @param items the files
     * @return the snapshot
     * @throws IllegalArgumentException when {@code backupDir} is not directly in the folder
     * @throws java.nio.file.NoSuchFileException when a required file is not there
     * @throws IOException when the volume has no room for the copies or a copy fails
     */
    public static Pinned capture(PinnedDirectory folder, Path backupDir, List<Item> items) throws IOException {
        return capture(folder, backupDir, items, FreeSpace.OF_THE_VOLUME);
    }

    /** As {@link #capture(PinnedDirectory, Path, List)}, with the room of the volume given, for a test. */
    static Pinned capture(PinnedDirectory folder, Path backupDir, List<Item> items, FreeSpace.Usable room) throws IOException {
        Path backup = backupDir.toAbsolutePath();
        Path name = backup.getFileName();
        if (name == null || !Objects.equals(backup.getParent(), folder.path())) {
            throw new IllegalArgumentException("The backup folder is not directly in the folder");
        }
        List<String> there = folder.listNames();
        List<Item> wanted = items.stream().filter(item -> item.required() || there.contains(item.name())).toList();
        long needed = 0;
        for (Item item : wanted) {
            needed += Files.readAttributes(folder.path().resolve(item.name()), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).size();
        }
        FreeSpace.require(backup, needed, room);
        Map<String, String> digests = new HashMap<>();
        try (PinnedDirectory copies = folder.openDirectory(name.toString())) {
            for (Item item : wanted) {
                copies.writeAtomic(item.name(), PinnedDirectory.NewFileMode.PRIVATE,
                        out -> digests.put(item.name(), Digests.copy(sink -> folder.copySizedTo(item.name(), sink), out)));
            }
        }
        return new Pinned(name.toString(), List.copyOf(items), Map.copyOf(digests));
    }

    /** The files of a pinned folder as they were, saved in a folder in it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class Pinned {

        private final String backupName;
        private final List<Item> items;
        private final Map<String, String> digests;

        /**
         * Puts the files back: a saved file only with the bytes that were saved, and a file that was not there is deleted. Every file is tried.
         *
         * @param folder the folder the snapshot was taken of
         * @return what could not be put back; empty when everything is as it was
         */
        public List<Failure> restore(PinnedDirectory folder) {
            List<Failure> failures = new ArrayList<>();
            try (PinnedDirectory copies = folder.openDirectory(backupName)) {
                for (Item item : items) {
                    try {
                        restore(folder, copies, item);
                    } catch (IOException | RuntimeException failure) {
                        failures.add(new Failure(folder.path().resolve(item.name()), failure));
                    }
                }
            } catch (IOException | RuntimeException failure) {
                failures.add(new Failure(folder.path().resolve(backupName), failure));
            }
            return List.copyOf(failures);
        }

        private void restore(PinnedDirectory folder, PinnedDirectory copies, Item item) throws IOException {
            String expected = digests.get(item.name());
            if (expected == null) {
                folder.deleteIfExists(item.name());
                return;
            }
            // the digest is taken of the bytes written into the new file, which gets the name only when they are the saved ones
            folder.writeAtomic(item.name(), item.restoredMode(), out -> {
                if (!expected.equals(Digests.copy(sink -> copies.copySizedTo(item.name(), sink), out))) {
                    throw new FileSystemException(copies.path().resolve(item.name()).toString(), null, "not the bytes that were saved");
                }
            });
        }
    }
}
