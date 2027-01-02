// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Writer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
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
 * <p>{@link #write} is the publication of a file with a secret in it: the draft is protected by a {@link PathProtection} before its first byte is written.
 *
 * <p>A publication that fails and cannot remove its draft either tells both: the failure to remove it is a suppressed exception of the failure. A draft that cannot be removed after a
 * publication that did not fail is only logged.
 *
 * <p>{@link Retry} is how long a refusal by a file that is open elsewhere is waited out, for a replacement and, with {@link Retry#whileDenied}, for a read.
 *
 * <p>{@link #replaceWithProperties} is the whole of the first publication for a properties file: it makes the draft, writes it and puts it in place. It differs from
 * {@link #replace} in one thing: a draft that cannot be removed is told to the caller also when nothing else failed.
 */
public final class AtomicFiles {
    /** How much of the target's name a draft name takes, in UTF-8 bytes: with the random part the name stays within the 255 that file systems allow. */
    private static final int DRAFT_NAME_BYTES = 200;
    /** The longest name of a file, in bytes, that every file system takes; some take more. */
    private static final int NAME_BYTES = 255;
    /** How much of the target's name the shortened name of a lock file keeps, beside a digest of the whole name. */
    private static final int TURNS_NAME_BYTES = 150;

    /** The programs of one JVM take turns here: a {@link FileLock} is held for the whole JVM and keeps out other programs only. */
    private static final Object IN_THIS_JVM = new Object();

    private AtomicFiles() {
    }

    /** What {@link #write} may take the place of. A directory is always refused. */
    public enum Existing {
        /** Nothing, or a plain file. */
        PLAIN_FILE,
        /** Nothing, a plain file, or a link or special file: the entry is replaced, never what it leads to. */
        ANY_FILE,
        /** Nothing: a {@link FileAlreadyExistsException} when something has the name. */
        NOTHING
    }

    /** Whether {@link #write} waits for the bytes to reach the storage device. */
    public enum Durability {
        /** The operating system writes them in its own time. */
        NONE,
        /**
         * The draft is forced to the device before it gets its name, and the entry of the new name in its folder after. A system that does not open a folder as a channel (Windows
         * does not) offers nothing to force the entry with, so only the bytes are forced there.
         */
        FORCED
    }

    /** The clock and the pauses of a {@link Retry}. */
    public interface Waiting {
        /** The clock and the sleep of the platform. */
        Waiting SYSTEM = new Waiting() {
            @Override
            public long nanoTime() {
                return System.nanoTime();
            }

            @Override
            public void pause(Duration duration) throws InterruptedException {
                Thread.sleep(duration);
            }
        };

        /**
         * Returns the time of a clock that only goes forward, as {@link System#nanoTime} gives it.
         *
         * @return nanoseconds from an arbitrary origin
         */
        long nanoTime();

        /**
         * Pauses the calling thread.
         *
         * @param duration how long
         * @throws InterruptedException when the thread is interrupted before or during the pause
         */
        void pause(Duration duration) throws InterruptedException;
    }

    /**
     * One try of what another program can refuse for a while.
     *
     * @param <T> what it answers
     */
    @FunctionalInterface
    public interface Attempt<T extends @Nullable Object> {
        /**
         * Tries once.
         *
         * @return the answer
         * @throws IOException when it fails; an {@link AccessDeniedException} is the refusal that is tried again
         */
        T run() throws IOException;
    }

    /**
     * How often something that the system refused because a file is open elsewhere is tried again: after {@code first}, then after twice as long each time up to {@code max}, for at
     * most {@code limit} in all.
     *
     * @param first the first pause
     * @param max the longest pause
     * @param limit the time after which the refusal is thrown; zero tries once
     * @param waiting the clock and the pauses
     */
    public record Retry(Duration first, Duration max, Duration limit, Waiting waiting) {
        /** One attempt. */
        public static final Retry NONE = new Retry(Duration.ZERO, Duration.ZERO, Duration.ZERO, Waiting.SYSTEM);

        /**
         * Checks the durations.
         *
         * @throws IllegalArgumentException when one is negative, or when there is a limit and no pause
         */
        public Retry {
            Objects.requireNonNull(waiting, "waiting");
            if (first.isNegative() || max.isNegative() || limit.isNegative()) {
                throw new IllegalArgumentException("A duration of a retry is negative");
            }
            if (!limit.isZero() && (first.isZero() || max.compareTo(first) < 0)) {
                throw new IllegalArgumentException("A retry needs a first pause and a longest pause that is not shorter");
            }
        }

        /**
         * Runs {@code attempt} until it answers, as long as it is refused with an {@link AccessDeniedException} and the limit is not spent: a read of a file that Windows refuses to
         * open for the moment in which another file is moved over it, for one. Any other failure is thrown at once. An interrupted thread stops waiting, keeps its interrupt status and
         * gets the refusal, with the interruption suppressed in it.
         *
         * @param <T> what the attempt answers
         * @param attempt what is tried
         * @return its answer
         * @throws AccessDeniedException the last refusal, when the limit is spent
         * @throws IOException when the attempt fails otherwise
         */
        public <T extends @Nullable Object> T whileDenied(Attempt<T> attempt) throws IOException {
            return retrying(Objects.requireNonNull(attempt, "attempt"), null);
        }

        /** As {@link #whileDenied}, and when {@code awaited} is given, a refusal with nothing at that path is not waited out. */
        private <T extends @Nullable Object> T retrying(Attempt<T> attempt, @Nullable Path awaited) throws IOException {
            long started = waiting.nanoTime();
            long pause = first.toNanos();
            while (true) {
                try {
                    return attempt.run();
                } catch (AccessDeniedException refused) {
                    long left = limit.toNanos() - (waiting.nanoTime() - started);
                    if (left <= 0 || awaited != null && Files.notExists(awaited, LinkOption.NOFOLLOW_LINKS)) {
                        throw refused;
                    }
                    try {
                        waiting.pause(Duration.ofNanos(Math.min(pause, left)));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        refused.addSuppressed(interrupted);
                        throw refused;
                    }
                    pause = Math.min(pause * 2, max.toNanos());
                }
            }
        }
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
        return Files.createTempFile(normalized.getParent(), "." + startOf(String.valueOf(normalized.getFileName()), DRAFT_NAME_BYTES) + "-", ".tmp", attributes);
    }

    /** As much of {@code name} as {@code limit} UTF-8 bytes take, cut between characters. */
    private static String startOf(String name, int limit) {
        int bytes = 0;
        int end = 0;
        while (end < name.length()) {
            int point = name.codePointAt(end);
            bytes += Character.toString(point).getBytes(StandardCharsets.UTF_8).length;
            if (bytes > limit) {
                break;
            }
            end += Character.charCount(point);
        }
        return name.substring(0, end);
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
        replace(draft, target, Retry.NONE);
    }

    /**
     * {@link #replace(Path, Path)} that waits out a reader: while the system refuses the replacement with an {@link AccessDeniedException} and the target is there, it is tried again as
     * {@code retry} says. A refusal with no target there has another cause and is thrown at once. An interrupted thread stops waiting, keeps its interrupt status and gets the refusal,
     * with the interruption suppressed in it.
     *
     * @param draft the finished draft file to publish (removed whether publication succeeds or fails)
     * @param target the target path to create or replace
     * @param retry how long to try again
     * @throws IllegalArgumentException when {@code target} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..}
     * @throws IOException when the draft cannot be moved (it is removed anyway)
     */
    public static void replace(Path draft, Path target, Retry retry) throws IOException {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(retry, "retry");
        consuming(draft, () -> {
            move(draft, requireTargetFile(target, "A folder root is not a file to replace: "), retry);
            return true;
        });
    }

    private static void move(Path draft, Path target, Retry retry) throws IOException {
        retry.retrying(() -> Files.move(draft, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING), target);
    }

    /**
     * Publishes {@code content} as the file {@code target}, protected before its first byte: the draft is created with the attributes of {@code protection}, its protection is made
     * certain ({@link PathProtection#settleNew}), the bytes are written, and only then does it get the name. The draft is removed whatever happens. A replacement of a file that
     * another program has open is tried again as {@code retry} says.
     *
     * @param target the file to publish
     * @param content its bytes
     * @param protection who may use the file
     * @param existing what the file may take the place of
     * @param durability whether the bytes, and then the name, are forced to the device
     * @param retry how long a refused replacement is tried again; {@link Existing#NOTHING} replaces nothing and is tried once
     * @throws IllegalArgumentException when {@code target} is empty, a root path, contains {@code ..}, or ends with {@code .} or {@code ..}
     * @throws FileAlreadyExistsException when {@code existing} is {@link Existing#NOTHING} and the name is taken
     * @throws IOException when the target is not one that may be replaced, or the draft cannot be made, protected, written or moved; with {@link Durability#FORCED} also when the
     *     entry of the name cannot be forced, and then the file may be there
     */
    public static void write(Path target, byte[] content, PathProtection protection, Existing existing, Durability durability, Retry retry) throws IOException {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(durability, "durability");
        Objects.requireNonNull(retry, "retry");
        Path normalized = requireTargetFile(target, "A folder root is not a file to write: ");
        requireReplaceable(normalized, existing);
        Path folder = Objects.requireNonNull(normalized.getParent(), "folder");
        Path draft = createDraft(normalized, protection.creation(folder, false));
        consuming(draft, () -> {
            protection.settleNew(draft);
            try (FileChannel channel = FileChannel.open(draft, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                // The stream writes until every byte is taken; one write of a channel may take only a part.
                Channels.newOutputStream(channel).write(content);
                if (durability == Durability.FORCED) {
                    channel.force(true);
                }
            }
            if (existing != Existing.NOTHING) {
                move(draft, normalized, retry);
            } else if (!giveName(draft, normalized)) {
                throw new FileAlreadyExistsException(normalized.toString());
            }
            if (durability == Durability.FORCED) {
                forceFolder(folder);
            }
            return true;
        });
    }

    /** Forces the entry of a new name to the device, where the system opens a folder as a channel; where it does not, there is nothing to force with. */
    private static void forceFolder(Path folder) throws IOException {
        FileChannel channel;
        try {
            channel = FileChannel.open(folder, StandardOpenOption.READ);
        } catch (IOException notOpenable) {
            log().log(System.Logger.Level.DEBUG, "The folder is not opened as a channel; its entry is not forced ({0})", notOpenable.getClass().getSimpleName());
            return;
        }
        try (channel) {
            channel.force(true);
        }
    }

    private static void requireReplaceable(Path target, Existing existing) throws IOException {
        Optional<BasicFileAttributes> there = PathGuards.attributesIfPresent(target, LinkOption.NOFOLLOW_LINKS);
        if (there.isEmpty()) {
            return;
        }
        BasicFileAttributes attributes = there.orElseThrow();
        if (existing == Existing.NOTHING) {
            throw new FileAlreadyExistsException(target.toString());
        }
        if (attributes.isDirectory() && !PathGuards.isLinkOrReparse(attributes)) {
            throw new FileSystemException(target.toString(), null, "a directory is not replaced");
        }
        if (existing == Existing.PLAIN_FILE && !attributes.isRegularFile()) {
            throw new FileSystemException(target.toString(), null, "not a plain file");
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
        return consuming(draft, () -> giveName(draft, requireTargetFile(target, "A folder root is not a file to create: ")));
    }

    /** {@link #createNew} without the removal of the draft. */
    private static boolean giveName(Path draft, Path target) throws IOException {
        try {
            Files.createLink(target, draft);
            return true;
        } catch (FileAlreadyExistsException taken) {
            log().log(System.Logger.Level.DEBUG, "The name is taken ({0})", taken.getClass().getSimpleName());
            return false;
        } catch (UnsupportedOperationException | IOException noLinks) {
            log().log(System.Logger.Level.DEBUG, "No hard link here; the draft is moved without replacing, under a lock. ({0})", noLinks.getClass().getSimpleName());
        }
        return moveInTurn(draft, target);
    }

    /**
     * Moves the draft to a name no file has, one writer at a time. A move that does not replace looks whether the name is taken and then renames, which are two steps on a POSIX system,
     * so a lock file beside the target keeps the writers of every program apart. The lock file stays: removing it would let a writer lock a new one while another still waits for the old.
     * The lock file of {@code name} is {@code .name.lock}; where that is too long for the file system, its name is the start of {@code name} and a digest of it.
     */
    static boolean moveInTurn(Path draft, Path target) throws IOException {
        Path normalized = requireTargetFile(target, "A folder root is not a file to create: ");
        synchronized (IN_THIS_JVM) {
            try (FileChannel channel = openTurns(normalized); FileLock turn = channel.lock()) {
                log().log(System.Logger.Level.DEBUG, "The turn to name a file is taken: {0}", turn.getClass().getSimpleName());
                Files.move(draft, normalized);
                return true;
            } catch (FileAlreadyExistsException taken) {
                log().log(System.Logger.Level.DEBUG, "The name is taken ({0})", taken.getClass().getSimpleName());
                return false;
            }
        }
    }

    private static FileChannel openTurns(Path target) throws IOException {
        String name = String.valueOf(target.getFileName());
        String full = "." + name + ".lock";
        Path turns = target.resolveSibling(full);
        try {
            return FileChannel.open(turns, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        } catch (FileSystemException refused) {
            // A file system that takes the long name (one that counts characters, say) keeps it, so that every program that already takes turns there finds the same file.
            if (refused instanceof AccessDeniedException || full.getBytes(StandardCharsets.UTF_8).length <= NAME_BYTES || Files.exists(turns)) {
                throw refused;
            }
            log().log(System.Logger.Level.DEBUG, "The name of the lock file is too long; a short one is taken. ({0})", refused.getClass().getSimpleName());
            return FileChannel.open(target.resolveSibling(shortTurnsName(name)), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        }
    }

    /** The same name for every spelling of {@code name} that a file system may take for one file (letter case, composed or not). */
    private static String shortTurnsName(String name) {
        String folded = Normalizer.normalize(name, Normalizer.Form.NFC).toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(folded.getBytes(StandardCharsets.UTF_8));
            return "." + startOf(name, TURNS_NAME_BYTES) + "." + HexFormat.of().formatHex(digest) + ".lock";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Every Java platform has SHA-256", impossible);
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

    private static System.Logger log() {
        return System.getLogger(AtomicFiles.class.getName());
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

    /** Runs a publication that consumes the draft: it is removed however the publication ends. */
    private static <T> T consuming(Path draft, Attempt<T> publication) throws IOException {
        Throwable failure = null;
        try {
            return publication.run();
        } catch (IOException | RuntimeException | Error failed) {
            failure = failed;
            throw failed;
        } finally {
            discard(draft, failure);
        }
    }

    /** Removes the draft. A draft that stays must not hide how the publication went: it is told inside the failure when there is one, and logged otherwise. */
    private static void discard(Path draft, @Nullable Throwable failure) {
        try {
            Files.deleteIfExists(draft);
        } catch (IOException | RuntimeException stays) {
            if (failure != null) {
                failure.addSuppressed(stays);
            } else {
                log().log(System.Logger.Level.WARNING, "A draft file could not be removed and stays beside its target ({0})", stays.getClass().getSimpleName());
            }
        }
    }
}
