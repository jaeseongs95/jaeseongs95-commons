// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Writer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.Objects;
import java.util.Properties;

import org.jspecify.annotations.Nullable;

/**
 * The one way a file is published whole: it is written under another name in the folder it will live in, and only then given its real name. So that a reader of the real name sees
 * the old file or the finished new one and never a half-written one, and so that a program that stops in between leaves a draft and no damaged file.
 *
 * <p>There are two publications because they promise different things. {@link #replace} puts the draft in the place of whatever file has the name (an update of a file that is
 * kept current). {@link #createNew} gives the draft the name only when no file has it, and says which of two writers that raced for the name won (a value that is made once and never
 * replaced). They are written with the JDK's own file operations, so the answer is the same on every operating system; no program is started.
 *
 * <p>The draft is always beside the target, on the same file system, where a move is a rename. {@link #createDraft} makes one, with the permission the caller gives from its first
 * instant. {@link #replace} and {@link #createNew} consume the draft: it is removed when they return or throw.
 *
 * <p>{@link #replaceWithProperties} is the whole of the first publication for a properties file: it makes the draft, writes it and puts it in place. It differs from
 * {@link #replace} in one thing: a draft that cannot be removed is told to the caller, not only logged.
 */
public final class AtomicFiles {
    private static final System.Logger LOG = System.getLogger(AtomicFiles.class.getName());

    /** The programs of one JVM take turns here: a {@link FileLock} is held for the whole JVM and keeps out other programs only. */
    private static final Object IN_THIS_JVM = new Object();

    private AtomicFiles() {
    }

    /**
     * Makes an empty draft of {@code target} in the same folder, under a name no other file has. Without {@code attributes} the file gets what the JDK gives a temporary file, which
     * is private to its owner where the file system has POSIX permissions.
     *
     * @param target the eventual target path beside which the draft is created
     * @param attributes optional file attributes to set atomically on creation
     * @return the path of the newly created draft file
     * @throws IllegalArgumentException when {@code target} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..}
     * @throws IOException when creating the draft fails
     */
    public static Path createDraft(Path target, FileAttribute<?>... attributes) throws IOException {
        Path normalized = requireTargetFile(target, "A folder root has no file to draft: ");
        return Files.createTempFile(normalized.getParent(), "." + normalized.getFileName() + "-", ".tmp", attributes);
    }

    /**
     * Puts the finished draft in the place of the file named {@code target}, which may or may not be there. The move is one atomic step, so a reader of
     * {@code target} sees the old file or the new one on every system. A file system that cannot do that in one step refuses it, and the file is as it was: a plain move promises
     * no such thing. Windows adds that its rename over a name that another handle has open (a reader that is in the middle of its read) is refused, with the file left as it was.
     *
     * @param draft the finished draft file to publish (removed whether publication succeeds or fails)
     * @param target the target path to create or replace
     * @throws IllegalArgumentException when {@code target} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..}
     * @throws java.nio.file.AccessDeniedException when the system refuses the replacement because the target is open (the target is as it was; the draft is removed)
     * @throws java.nio.file.AtomicMoveNotSupportedException when the file system has no atomic move (the target is as it was; the draft is removed)
     * @throws IOException when the draft cannot be moved (it is removed anyway)
     */
    public static void replace(Path draft, Path target) throws IOException {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(target, "target");
        try {
            Path normalized = requireTargetFile(target, "A folder root is not a file to replace: ");
            Files.move(draft, normalized, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            discard(draft);
        }
    }

    /**
     * Writes {@code properties} (as UTF-8 text) to a draft of its own beside {@code file} and puts the draft in its place. The move is one atomic step; a file system that
     * cannot make it refuses it and the file is as it was, because a plain move does not promise a reader a whole file. The draft is private to its owner where the file system
     * has POSIX permissions, and so is the file it becomes. The draft is removed whatever happens; a draft that cannot be removed is told as a suppressed exception of the
     * failure, or thrown when nothing else failed.
     *
     * @param file the properties file to create or replace
     * @param properties the properties to write
     * @param comment the comment line at the head of the file, or {@code null} for no comment
     * @throws NullPointerException when {@code file} or {@code properties} is {@code null}
     * @throws IllegalArgumentException when {@code file} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..}
     * @throws IOException when the file cannot be written or moved
     */
    public static void replaceWithProperties(Path file, Properties properties, @Nullable String comment) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(properties, "properties");
        Path normalized = requireTargetFile(file, "A folder root is not a file to write: ");
        Path draft = createDraft(normalized);
        Throwable failure = null;
        IOException leftover;
        try {
            try (Writer writer = Files.newBufferedWriter(draft, StandardCharsets.UTF_8)) {
                properties.store(writer, comment);
            }
            Files.move(draft, normalized, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException | Error failed) {
            failure = failed;
            throw failed;
        } finally {
            IOException stays = deleteDraft(draft);
            if (stays != null && failure != null) {
                failure.addSuppressed(stays);
            }
            leftover = failure == null ? stays : null;
        }
        if (leftover != null) {
            throw leftover;
        }
    }

    /**
     * Gives the finished draft the name {@code target} only if no file has it, never replacing one. Two writers that race for the
     * name are told apart: one gets {@code true}, the other {@code false} and the file is the first's, whole. A hard link is the step that decides where the file system has them (it
     * fails when the name is taken, and the draft is the same file, so it is private to the same owner); where it has none, the writers take turns ({@code moveInTurn}).
     *
     * @param draft the finished draft file to publish (removed whether publication succeeds or fails)
     * @param target the target path to create if absent
     * @return {@code true} when the file now has the draft's content under {@code target}; {@code false} when a file had that name already (it is left as it was)
     * @throws IllegalArgumentException when {@code target} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..} (the draft is removed anyway)
     * @throws IOException when neither step can be made for another reason than the name being taken (the draft is removed anyway)
     */
    public static boolean createNew(Path draft, Path target) throws IOException {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(target, "target");
        try {
            Path normalized = requireTargetFile(target, "A folder root is not a file to create: ");
            try {
                Files.createLink(normalized, draft);
                return true;
            } catch (FileAlreadyExistsException taken) {
                LOG.log(System.Logger.Level.DEBUG, "The name is taken ({0})", taken.getClass().getSimpleName());
                return false;
            } catch (UnsupportedOperationException | IOException noLinks) {
                LOG.log(System.Logger.Level.DEBUG, "No hard link here; the draft is moved without replacing, under a lock. ({0})", noLinks.getClass().getSimpleName());
            }
            return moveInTurn(draft, normalized);
        } finally {
            discard(draft);
        }
    }

    /**
     * Moves the draft to a name no file has, one writer at a time. A move that does not replace looks whether the name is taken and then renames, which are two steps on a POSIX system,
     * so a lock file beside the target keeps the writers of every program apart. The lock file stays: removing it would let a writer lock a new one while another still waits for the old.
     */
    static boolean moveInTurn(Path draft, Path target) throws IOException {
        Path normalized = requireTargetFile(target, "A folder root is not a file to create: ");
        Path turns = normalized.resolveSibling("." + normalized.getFileName() + ".lock");
        synchronized (IN_THIS_JVM) {
            try (FileChannel channel = FileChannel.open(turns, StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock turn = channel.lock()) {
                LOG.log(System.Logger.Level.DEBUG, "The turn to name a file is taken: {0}", turn.getClass().getSimpleName());
                Files.move(draft, normalized);
                return true;
            } catch (FileAlreadyExistsException taken) {
                LOG.log(System.Logger.Level.DEBUG, "The name is taken ({0})", taken.getClass().getSimpleName());
                return false;
            }
        }
    }

    /**
     * Validates that {@code target} names a concrete file (non-empty, no {@code ..} traversal segments, not a root, and not ending with {@code .} or {@code ..}) and returns its
     * normalized absolute form so lexical checks and file operations inspect the exact same path.
     *
     * @param target the candidate target file path
     * @return the validated normalized absolute path
     * @throws NullPointerException when {@code target} is {@code null}
     * @throws IllegalArgumentException when {@code target} is empty, contains {@code ..}, is a root path, or ends with {@code .} or {@code ..}
     */
    public static Path requireTargetFile(Path target) {
        return requireTargetFile(target, "Target must name a concrete file without '..' segments: ");
    }

    private static Path requireTargetFile(Path target, String message) {
        Objects.requireNonNull(target, "target");
        if (target.toString().isEmpty()) {
            throw new IllegalArgumentException(message + target);
        }
        for (int i = 0; i < target.getNameCount(); i++) {
            if ("..".equals(target.getName(i).toString())) {
                throw new IllegalArgumentException(message + target);
            }
        }
        Path rawName = target.getFileName();
        if (rawName == null || rawName.toString().isEmpty() || ".".equals(rawName.toString())) {
            throw new IllegalArgumentException(message + target);
        }
        Path normalized = target.toAbsolutePath().normalize();
        if (normalized.getParent() == null || normalized.getFileName() == null) {
            throw new IllegalArgumentException(message + target);
        }
        return normalized;
    }

    /** Removes the draft; the failure to remove it, or null. */
    private static @Nullable IOException deleteDraft(Path draft) {
        try {
            Files.deleteIfExists(draft);
            return null;
        } catch (IOException stays) {
            return stays;
        }
    }

    /** The draft is a leftover once it has been moved or has failed to move: removing it must not hide how the publication went, so a draft that stays is only reported. */
    private static void discard(Path draft) {
        try {
            Files.deleteIfExists(draft);
        } catch (IOException | RuntimeException stays) {
            LOG.log(System.Logger.Level.WARNING, "A draft file could not be removed and stays beside its target ({0})", stays.getClass().getSimpleName());
        }
    }
}
