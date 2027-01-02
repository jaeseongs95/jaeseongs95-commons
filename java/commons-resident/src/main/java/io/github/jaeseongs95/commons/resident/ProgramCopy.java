// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.securefiles.OwnedPath;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * The copies of a program file that actually run. A running program keeps its file open, and an open file cannot be replaced or deleted on every file system, so a program run from
 * the folder it was delivered in would block the update or the removal of that folder. A copy is written into a draft of its own and gets its name in one step, so a copy that
 * exists is complete. Every folder between the base and the copy, and the copy, are the account's own.
 *
 * <p>Where several programs share one root of copies, they hold {@link #lock} while they install, prune and start, so that none removes the copy another is about to run. A client of
 * an earlier release does not know this lock.
 */
public final class ProgramCopy {

    /** The file of the lock of a root of copies; {@link #pruneOtherBuilds} leaves it. */
    static final String LOCK_NAME = ".lock";
    private static final long REMOVE_FIRST_WAIT_MILLIS = 5;
    private static final long REMOVE_LONGEST_WAIT_MILLIS = 50;
    // A client that starts a program for a call has only seconds, so it does not wait long for a removal.
    private static final long REMOVE_WAIT_LIMIT_MILLIS = 1_000;

    private final Path base;
    private final PathProtection protection;
    private final Ticker ticker;

    /**
     * Copies below a folder, with the waits of the platform.
     *
     * @param base the folder below which the copies are, such as the home of the account
     * @param protection who may use what is made
     */
    public ProgramCopy(Path base, PathProtection protection) {
        this(base, protection, Ticker.SYSTEM);
    }

    /**
     * Copies below a folder.
     *
     * @param base the folder below which the copies are
     * @param protection who may use what is made
     * @param ticker the pauses of a removal and the wait for the lock
     */
    public ProgramCopy(Path base, PathProtection protection, Ticker ticker) {
        this.base = Objects.requireNonNull(base, "base");
        this.protection = Objects.requireNonNull(protection, "protection");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
    }

    /**
     * The copy {@code folder/name} of {@code source}; made now if it does not exist. A copy that is there is never replaced.
     *
     * @param source the file to copy
     * @param folder the folder of the copy, below the base
     * @param name the file name of the copy
     * @return the copy
     * @throws IOException when the copy or a folder of it is not the account's own, or the copy holds other bytes than the source
     */
    public Path install(Path source, Path folder, String name) throws IOException {
        OwnerFolders.createBelow(base, folder, protection);
        Path copy = folder.resolve(name);
        if (!Files.exists(copy, LinkOption.NOFOLLOW_LINKS)) {
            create(source, copy);
        }
        OwnedPath.require(copy);
        if (Files.mismatch(source, copy) >= 0) {
            throw new FileSystemException(copy.toString(), null, "it is not the program of this version; remove the file and try again");
        }
        return copy;
    }

    private void create(Path source, Path copy) throws IOException {
        try {
            // false: another client made the copy first, and it is complete, because a copy gets its name in one step
            AtomicFiles.createNew(draft(source, copy), copy);
        } catch (IOException failure) {
            if (!Files.exists(copy, LinkOption.NOFOLLOW_LINKS)) {
                throw failure;
            }
        }
    }

    /**
     * Brings the copy {@code folder/name} to the bytes of {@code source}. A copy that is in use and cannot be replaced stays as it is. The new copy takes the place in one step
     * where the file system can do that; where it cannot, the copy may be missing for a moment.
     *
     * @param source the file to copy
     * @param folder the folder of the copy, below the base
     * @param name the file name of the copy
     * @return whether the copy holds the bytes of the source now
     * @throws IOException when there is no copy afterwards, or the copy is not the account's own
     */
    public boolean replace(Path source, Path folder, String name) throws IOException {
        OwnerFolders.createBelow(base, folder, protection);
        Path copy = folder.resolve(name);
        boolean there = Files.exists(copy, LinkOption.NOFOLLOW_LINKS);
        if (there) {
            OwnedPath.require(copy);
            if (Files.mismatch(source, copy) < 0) {
                return true;
            }
        }
        Path draft = null;
        try {
            draft = draft(source, copy);
            moveOver(draft, copy);
            return true;
        } catch (IOException inUse) {
            if (draft != null) {
                discard(draft, inUse);
            }
            if (!there) {
                throw inUse;
            }
            // a process runs the copy of an earlier release, which goes on working; a later start replaces it
            return false;
        }
    }

    /** Not {@link AtomicFiles#replace}: that refuses a file system without an atomic move, and removes the draft. */
    private static void moveOver(Path draft, Path copy) throws IOException {
        try {
            Files.move(draft, copy, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException withoutIt) {
            Files.move(draft, copy, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** A draft beside the copy that holds the bytes of the source, private before its first byte; none is left when it cannot be made. */
    private Path draft(Path source, Path copy) throws IOException {
        // by the real path of the folder, so that a link put in its way meanwhile is not followed when the draft is deleted
        Path target = PinnedDirectory.real(copy);
        Path draft = AtomicFiles.createDraft(target, protection.creation(target, false));
        try {
            protection.settleNew(draft);
            try (InputStream in = Files.newInputStream(source);
                    OutputStream out = Channels.newOutputStream(Files.newByteChannel(draft, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))) {
                in.transferTo(out);
            }
        } catch (IOException | RuntimeException failure) {
            discard(draft, failure);
            throw failure;
        }
        return draft;
    }

    private static void discard(Path draft, Exception failure) {
        try {
            PinnedDirectory.discard(draft);
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    /**
     * The lock of a root of copies, made if it is missing.
     *
     * @param root the folder of the copies, below the base
     * @param wait how long to wait while another program holds it
     * @return what releases the lock
     * @throws io.github.jaeseongs95.commons.files.FileLocks.Busy when it stays held
     * @throws IOException when the folder or the lock file cannot be made or used
     */
    public Closeable lock(Path root, Duration wait) throws IOException {
        OwnerFolders.createBelow(base, root, protection);
        Path file = root.resolve(LOCK_NAME);
        OwnerFolders.createIfMissing(file, protection);
        return ticker.awaitLock(file, wait.toMillis());
    }

    /**
     * Removes the folders of other builds in {@code root}, as far as nobody holds them: a running program of another build keeps its copy, which stays until a later start.
     * Nothing is removed through a link.
     *
     * @param root the folder whose entries are the folders of the builds
     * @param keep the build to keep
     * @return how many could not be removed
     * @throws IOException when the root cannot be read
     */
    public int pruneOtherBuilds(Path root, String keep) throws IOException {
        Path above = root.getParent();
        if (above == null || notPlainDirectory(above) || notPlainDirectory(root)) {
            return 0;
        }
        int kept = 0;
        try (DirectoryStream<Path> builds = Files.newDirectoryStream(root)) {
            for (Path build : builds) {
                String name = String.valueOf(build.getFileName());
                if (!Objects.equals(keep, name) && !LOCK_NAME.equals(name) && !remove(build)) {
                    kept++;
                }
            }
        }
        return kept;
    }

    private boolean remove(Path build) throws IOException {
        BasicFileAttributes attributes = readAttributesIfPresent(build);
        if (attributes == null) {
            return true;
        }
        if (PathGuards.isLinkOrReparse(attributes) || !attributes.isDirectory()) {
            return deleteWithBackoff(build);
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(build)) {
            for (Path entry : entries) {
                if (!deleteWithBackoff(entry)) {
                    return false;
                }
            }
        } catch (IOException unreadable) {
            // a folder of another build that cannot be listed stays, and the caller counts it
            return false;
        }
        return deleteWithBackoff(build);
    }

    /** Deletes the path, with short pauses while an ending process still holds it open after its exit. */
    private boolean deleteWithBackoff(Path path) {
        long waited = 0;
        long wait = REMOVE_FIRST_WAIT_MILLIS;
        while (true) {
            try {
                Files.deleteIfExists(path);
                return true;
            } catch (DirectoryNotEmptyException nonEmpty) {
                return false;
            } catch (IOException inUse) {
                long pause = Math.min(wait, REMOVE_WAIT_LIMIT_MILLIS - waited);
                if (pause <= 0) {
                    return false;
                }
                try {
                    ticker.sleep(pause);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                waited += pause;
                wait = Math.min(wait * 2, REMOVE_LONGEST_WAIT_MILLIS);
            }
        }
    }

    private static boolean notPlainDirectory(Path path) throws IOException {
        BasicFileAttributes attributes = readAttributesIfPresent(path);
        return attributes == null || !attributes.isDirectory() || PathGuards.isLinkOrReparse(attributes);
    }

    private static @Nullable BasicFileAttributes readAttributesIfPresent(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }
}
