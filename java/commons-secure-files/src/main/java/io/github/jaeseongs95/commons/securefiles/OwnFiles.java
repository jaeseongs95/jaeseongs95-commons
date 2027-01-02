// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * The files and folders that a program makes for itself and reads again.
 *
 * <p><b>Creation is private from the first instant</b>, by the protection that is given, and what cannot be made private is removed again.
 *
 * <p><b>Reading and using what exists does not look at who may reach it.</b> Only what is not of the expected kind is refused.
 *
 * <p><b>What is made inside a storage is never reached through a link.</b> A stored file is opened with {@link LinkOption#NOFOLLOW_LINKS}, so that it cannot be swapped for a link
 * between a check and the open, inside a folder that has to be a real folder (no link, no junction or other reparse point). The paths that the caller sets (the storage folder, a key
 * folder, a key file) may lead through links; {@link #requireOutside} judges where they lead.
 *
 * <p>A refusal is an {@link UnsafePathException}; every other {@link IOException} is a failure to look or to write. A folder that is gone is a {@link NoSuchFileException}.
 */
public final class OwnFiles {

    private final PathProtection protection;

    /**
     * The files that {@code protection} keeps.
     *
     * @param protection who may use what is made here
     */
    public OwnFiles(PathProtection protection) {
        this.protection = Objects.requireNonNull(protection, "protection");
    }

    /**
     * Opens a stored file for reading and writing and creates it, private from its first instant, when it is missing; of two first requests one creates it and the other opens it.
     *
     * @param file the file; its folder has to be a real folder
     * @return the channel, which the caller closes
     * @throws UnsafePathException when the folder or what stands at the path is not as it must be
     * @throws IOException when the file cannot be opened or made
     */
    public FileChannel openReadWrite(Path file) throws IOException {
        requireOwnFolder(file);
        try {
            return create(file);
        } catch (FileAlreadyExistsException existing) {
            System.getLogger(OwnFiles.class.getName()).log(System.Logger.Level.DEBUG, "The file is there; it is opened ({0})", existing.getClass().getSimpleName());
            return open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
        }
    }

    /**
     * Opens a stored file that has to exist for reading and writing, and never creates it.
     *
     * @param file the file; its folder has to be a real folder
     * @return the channel, which the caller closes
     * @throws NoSuchFileException when there is no file
     * @throws UnsafePathException when the folder or what stands at the path is not as it must be
     * @throws IOException when the file cannot be opened
     */
    public FileChannel openExistingReadWrite(Path file) throws IOException {
        requireOwnFolder(file);
        return open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
    }

    /**
     * Opens an existing stored file for reading.
     *
     * @param file the file; its folder has to be a real folder
     * @return the channel, which the caller closes
     * @throws UnsafePathException when there is no file, or the folder or what stands at the path is not as it must be
     * @throws IOException when the file cannot be opened
     */
    public FileChannel openRead(Path file) throws IOException {
        requireOwnFolder(file);
        // the defined answer for nothing there or a folder (opening a folder fails differently on each system); the open that follows does not follow a link either
        try {
            requireOwnFile(file);
        } catch (NoSuchFileException missing) {
            throw new UnsafePathException(UnsafePathException.Reason.FILE_MISSING, file, missing);
        }
        return open(file, StandardOpenOption.READ);
    }

    /**
     * Creates a new empty private stored file, which must not exist.
     *
     * @param file the file; its folder has to be a real folder
     * @throws FileAlreadyExistsException when the name is taken
     * @throws UnsafePathException when the folder or the new file is not as it must be
     * @throws IOException when the file cannot be made
     */
    public void createFile(Path file) throws IOException {
        requireOwnFolder(file);
        create(file).close();
    }

    /**
     * Writes a new private key file, whose name must be free; the key folder may be reached through a link. One handle makes the file, is held while its protection is made certain,
     * writes the key and gives the file its name: the key never goes into a file that another account put at the path, and a file that could not be written in full is not left behind.
     *
     * @param file the key file
     * @param key its bytes
     * @throws FileAlreadyExistsException when the name is taken
     * @throws IOException when the file cannot be made private or written
     */
    public void writeNewKeyFile(Path file, byte[] key) throws IOException {
        Objects.requireNonNull(key, "key");
        Path folder = Objects.requireNonNull(file.toAbsolutePath().getParent(), "folder").toRealPath();
        NewFile privateFile = NewFile.of(PinnedDirectory.NewFileMode.PRIVATE).over(AtomicFiles.Existing.NOTHING).protectedBy(protection);
        try (PinnedDirectory pinned = PinnedDirectory.open(folder)) {
            pinned.writeAtomic(Objects.requireNonNull(file.getFileName(), "name").toString(), privateFile, out -> out.write(key));
        }
    }

    /**
     * Opens an existing key file for reading. The key file and its folder are set by the caller, so a link is followed.
     *
     * @param file the key file
     * @return the channel, which the caller closes
     * @throws UnsafePathException when there is no regular file
     * @throws IOException when the file cannot be looked at or opened
     */
    public FileChannel openKeyFile(Path file) throws IOException {
        requireFile(file);
        return FileChannel.open(file, StandardOpenOption.READ);
    }

    /**
     * Makes the folder, private from its first instant, when it is missing, and requires it to be a folder. A missing parent and its missing ancestors are made first with the default
     * attributes of the file system: only the folder itself is private. A folder that exists is used as it is.
     *
     * @param directory the folder
     * @throws UnsafePathException when something else stands there, or the new folder cannot be made private
     * @throws IOException when the folder cannot be looked at or made
     */
    public void ensureDirectory(Path directory) throws IOException {
        if (PathGuards.attributesIfPresent(directory).isEmpty()) {
            Path parent = directory.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try {
                createPrivate(directory);
            } catch (FileAlreadyExistsException madeByAnother) {
                System.getLogger(OwnFiles.class.getName()).log(System.Logger.Level.DEBUG, "Another made the folder ({0})", madeByAnother.getClass().getSimpleName());
            }
        }
        requireDirectory(directory);
    }

    /**
     * Requires an existing folder; a link is followed to the folder it points at.
     *
     * @param directory the folder
     * @throws UnsafePathException when there is none
     * @throws IOException when it cannot be looked at
     */
    public void requireDirectory(Path directory) throws IOException {
        requireKind(directory, true);
    }

    /**
     * Requires an existing regular file; a link is followed to the file it points at.
     *
     * @param file the file
     * @throws UnsafePathException when there is none
     * @throws IOException when it cannot be looked at
     */
    public void requireFile(Path file) throws IOException {
        requireKind(file, false);
    }

    /**
     * Requires the folder that holds the stored file to be a real folder: no link, no junction or other reparse point.
     *
     * @param file the stored file, which need not be there
     * @throws NoSuchFileException when the folder is not there
     * @throws UnsafePathException when it is no real folder
     * @throws IOException when it cannot be looked at
     */
    public static void requireOwnFolder(Path file) throws IOException {
        requireOwnDirectory(Objects.requireNonNull(file.toAbsolutePath().getParent(), "folder"));
    }

    /**
     * Requires {@code folder} to be a real folder: a Windows junction reads as a folder and as a reparse point at once, so a check that asks only whether it is a folder would pass it.
     *
     * @param folder the folder
     * @throws NoSuchFileException when nothing is there
     * @throws UnsafePathException when it is no real folder
     * @throws IOException when it cannot be looked at
     */
    public static void requireOwnDirectory(Path folder) throws IOException {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NotDirectoryException standsInTheWay) {
            throw new UnsafePathException(UnsafePathException.Reason.FOLDER_NOT_OWN, folder, standsInTheWay);
        }
        if (!isOwnDirectory(attributes)) {
            throw new UnsafePathException(UnsafePathException.Reason.FOLDER_NOT_OWN, folder);
        }
    }

    /**
     * Whether attributes that were read without following a link are those of a real folder.
     *
     * @param attributes the attributes
     * @return whether it is no link, junction or file
     */
    public static boolean isOwnDirectory(BasicFileAttributes attributes) {
        return attributes.isDirectory() && !PathGuards.isLinkOrReparse(attributes);
    }

    /**
     * Requires {@code keys}, a key folder or a key file, to lie outside {@code storage} once the links of both paths are followed ({@link PathGuards#leadsInto}). Neither has to exist.
     *
     * @param keys the key folder or file
     * @param storage the folder of the storage
     * @throws UnsafePathException when the keys lead into the storage
     * @throws IOException when a path cannot be looked at
     */
    public void requireOutside(Path keys, Path storage) throws IOException {
        if (PathGuards.leadsInto(keys, storage)) {
            throw new UnsafePathException(UnsafePathException.Reason.KEYS_IN_STORAGE, keys);
        }
    }

    private static void requireKind(Path path, boolean directory) throws IOException {
        UnsafePathException.Reason wrong = directory ? UnsafePathException.Reason.DIRECTORY_EXPECTED_NOT_FILE : UnsafePathException.Reason.FILE_EXPECTED_NOT_DIRECTORY;
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            if (directory ? !attributes.isDirectory() : !attributes.isRegularFile()) {
                throw new UnsafePathException(wrong, path);
            }
        } catch (NoSuchFileException | NotDirectoryException missing) {
            // nothing is there, or a file stands in the way of the path: a defined answer, not a failure of the disk
            throw new UnsafePathException(directory ? UnsafePathException.Reason.DIRECTORY_MISSING : UnsafePathException.Reason.FILE_MISSING, path, missing);
        }
    }

    private void createPrivate(Path directory) throws IOException {
        Path made = PinnedDirectory.real(directory);
        try {
            Files.createDirectory(directory, protection.creation(directory, true));
        } catch (ExposedPathException unprotectable) {
            throw new UnsafePathException(UnsafePathException.Reason.NO_PROTECTION, directory, unprotectable);
        }
        try (PendingCleanup cleanup = new PendingCleanup(made)) {
            settle(directory);
            cleanup.keep();
        }
    }

    /** Creates the stored file and opens it. One whose protection could not be made certain is deleted again: the next request would take it for a file that was there. */
    private FileChannel create(Path file) throws IOException {
        Path made = PinnedDirectory.real(file);
        FileChannel channel;
        try {
            // a creation never follows a link: a link already at the path makes it fail as an existing file
            channel = FileChannel.open(file, Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.READ, StandardOpenOption.WRITE), protection.creation(file, false));
        } catch (ExposedPathException unprotectable) {
            throw new UnsafePathException(UnsafePathException.Reason.NO_PROTECTION, file, unprotectable);
        }
        try (Checked created = new Checked(channel, made)) {
            settle(file);
            requireOwnFile(file);
            return created.pass();
        }
    }

    private void settle(Path justMade) throws IOException {
        try {
            protection.settleNew(justMade);
        } catch (ExposedPathException exposed) {
            throw new UnsafePathException(UnsafePathException.Reason.NEW_PATH_EXPOSED, justMade, exposed);
        }
    }

    /** Opens a stored file that exists, without following a link, and requires what was opened to be a regular file. */
    private static FileChannel open(Path file, OpenOption... options) throws IOException {
        Set<OpenOption> noFollow = new HashSet<>(List.of(options));
        noFollow.add(LinkOption.NOFOLLOW_LINKS);
        FileChannel channel;
        try {
            channel = FileChannel.open(file, noFollow);
        } catch (NoSuchFileException | FileAlreadyExistsException defined) {
            throw defined;
        } catch (IOException refused) {
            // the JDK reports the refused link as a FileSystemException on Windows and as a plain IOException (ELOOP) on Linux
            if (isLink(file, refused)) {
                throw new UnsafePathException(UnsafePathException.Reason.LINK_IN_STORAGE, file, refused);
            }
            throw refused;
        }
        try (Checked opened = new Checked(channel, null)) {
            requireOwnFile(file);
            return opened.pass();
        }
    }

    /** Whether a link stands at a file whose open was refused. When that cannot be read, the open stays the failure that is told. */
    private static boolean isLink(Path file, IOException refused) {
        try {
            return PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).filter(PathGuards::isLinkOrReparse).isPresent();
        } catch (IOException unreadable) {
            refused.addSuppressed(unreadable);
            return false;
        }
    }

    private static void requireOwnFile(Path file) throws IOException {
        if (!Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
            throw new UnsafePathException(UnsafePathException.Reason.FILE_EXPECTED_NOT_LINK, file);
        }
    }

    /** An open channel that is still being checked: closed unless it passed. A file that was created for it is deleted as well. */
    private static final class Checked implements AutoCloseable {

        private final FileChannel channel;
        private final @Nullable Path created;
        private boolean passed;

        Checked(FileChannel channel, @Nullable Path created) {
            this.channel = channel;
            this.created = created;
        }

        FileChannel pass() {
            passed = true;
            return channel;
        }

        @Override
        public void close() throws IOException {
            if (passed) {
                return;
            }
            try (channel) {
                if (created != null) {
                    PinnedDirectory.discard(created);
                }
            }
        }
    }
}
