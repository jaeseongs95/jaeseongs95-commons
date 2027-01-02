// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * Whether a folder tells names that differ by case only apart. The JDK does not say (a {@link FileStore} has no such attribute), and the answer is not a fact of the operating
 * system or of the volume: a macOS volume may be either, and on one NTFS or case-folding Linux volume one folder may differ from the next. So the folder itself is asked: an
 * entry is looked up again by its name with one letter's case changed, and the file system either has that name too (it folds case) or does not (it keeps case).
 *
 * <p>What is asked, in order, and stops at the first answer: (1) an entry of the folder itself, which writes nothing; (2) when none has a letter to change (an empty folder, names
 * of digits), a file of a name that this probe makes, created in the folder and deleted again, after which the folder is given back the time of its last change (a comparison of
 * a tree of files takes a folder whose time changed for a change of it); (3) only when no file can be made there, the folder's own name and its ancestors'
 * names on the same volume, which tell the rule of the folders above and so the one a new folder is given. Nothing is decided from the operating system's name or from the
 * platform's path class.
 *
 * <p>A probe that cannot answer (an unreadable folder, a read-only volume with no letter in any name) is {@link Verdict#UNKNOWN}, never a guess, and it is not remembered, so a later
 * call may answer. {@link #distinguishesCase(Path)} reads {@code UNKNOWN} as "does not distinguish", the conservative default when checking whether two paths might collide. A definite
 * answer is remembered for the folder, as long as the probe is kept, so repeated comparisons ask each folder once.
 *
 * <p>A remembered answer belongs to the folder that was asked, not to its name. Where the file system gives no file key (Windows), a folder is told apart by the identity of the
 * {@link PathGuards.FileKeys} the probe was made with, and without one by its time of creation, which NTFS gives again to a folder made anew under a name just deleted.
 */
public final class CaseSensitivity {
    /** What a probe found about two forms of one name: two cases here, two Unicode spellings in {@link NormalizationSensitivity}. */
    public enum Verdict {
        /** Names that differ only by the form are different entries. */
        SENSITIVE,
        /** Names that differ only by the form are the same entry. */
        INSENSITIVE,
        /** The probe could not tell. */
        UNKNOWN
    }

    /**
     * Returns a name as a file system that takes two cases of a letter for one keys it. Two names are one where each character has the same simple upper case
     * ({@link Character#toUpperCase(int)}), one character for one: that is how NTFS compares names (its table maps each character to one upper-case character). The key writes
     * each class with its lower-case member where that member's upper case leads back to the class ({@code K} and {@code k} are {@code k}), so a key reads as lower-case
     * text; a character whose lower case belongs to another class stays its upper case. That keeps apart what a lower-case fold joins: the Kelvin sign (U+212A)
     * is upper case already and its lower case {@code k} is the class of {@code K}, so it stays the sign, and {@code K.txt} with the sign and {@code k.txt} are two names, as
     * NTFS has them. A file system that folds by the Unicode case-folding rules (a case-insensitive APFS volume) takes such a pair for one name; the key then holds two where the
     * file system has one, which such a check reads as two places: a change it refuses or counts, never one it lets pass unseen.
     *
     * @param name the path or file name text to fold
     * @return the case-folded key
     */
    public static String folded(String name) {
        StringBuilder key = new StringBuilder(name.length());
        name.codePoints().forEach(point -> {
            int upper = Character.toUpperCase(point);
            int lower = Character.toLowerCase(upper);
            key.appendCodePoint(Character.toUpperCase(lower) == upper ? lower : upper);
        });
        return key.toString();
    }

    /** Keeps one probe from listing a huge folder; with no answer among these a probe file decides, so nothing is lost. */
    private static final int ENTRIES_LOOKED_AT = 64;
    /** Keeps the memory of a long-running program bounded; a full cache is emptied and its folders are asked again. */
    private static final int MAX_REMEMBERED_FOLDERS = 4096;

    /**
     * A folder as it was when it was asked: a folder that was removed and made again under the same name is another one and may have another rule. The identity is the one of the
     * given keys, else the file key of the file system, else the time of creation.
     */
    record FolderKey(Path folder, @Nullable Object identity) {
        static FolderKey of(Path folder, PathGuards.@Nullable FileKeys keys) {
            try {
                BasicFileAttributes attributes = Files.readAttributes(folder, BasicFileAttributes.class);
                // The attributes are those of what the name leads to, so the keys are asked about that folder too.
                Object key = keys == null ? null : keys.of(folder.toRealPath(), attributes);
                if (key == null) {
                    key = attributes.fileKey();
                }
                return new FolderKey(folder, key != null ? key : attributes.creationTime());
            } catch (IOException unreadable) {
                log().log(System.Logger.Level.DEBUG, "The attributes of a folder cannot be read ({0})", unreadable.getClass().getSimpleName());
                return new FolderKey(folder, null);
            }
        }
    }

    private final Map<FolderKey, Verdict> rememberedFolders = new ConcurrentHashMap<>();
    private final Function<Path, Verdict> folderProbe;
    private final PathGuards.@Nullable FileKeys folderKeys;

    /**
     * A probe with a memory of its own. A program keeps one instance for its whole run, so that each folder is asked once.
     *
     * @param probeFilePrefix the start of the name of the file that the probe makes (and deletes again) in a folder that has no name to ask about (at least 3 characters; no {@code /}, {@code \}, {@code ..}, or NUL)
     * @throws NullPointerException when {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     */
    public CaseSensitivity(String probeFilePrefix) {
        String prefix = ProbeFiles.validatePrefix(probeFilePrefix);
        this.folderProbe = folder -> probeFolder(folder, prefix);
        this.folderKeys = null;
    }

    /**
     * As {@link #CaseSensitivity(String)}, telling a folder from one made anew under its name by {@code folderKeys}, for a file system that gives no file key.
     *
     * @param probeFilePrefix the start of the name of the probe file, as for {@link #CaseSensitivity(String)}
     * @param folderKeys the identity of a folder; where it answers {@code null} the folder is told apart as without it
     * @throws NullPointerException when an argument is {@code null}
     * @throws IllegalArgumentException when the prefix is not usable
     */
    public CaseSensitivity(String probeFilePrefix, PathGuards.FileKeys folderKeys) {
        String prefix = ProbeFiles.validatePrefix(probeFilePrefix);
        this.folderProbe = folder -> probeFolder(folder, prefix);
        this.folderKeys = Objects.requireNonNull(folderKeys, "folderKeys");
    }

    /** For the tests: what one folder's file system is asked with is given. */
    CaseSensitivity(Function<Path, Verdict> folderProbe) {
        this.folderProbe = Objects.requireNonNull(folderProbe, "folderProbe");
        this.folderKeys = null;
    }

    /** For the tests: as the one above, with the identities of the folders given. */
    CaseSensitivity(Function<Path, Verdict> folderProbe, PathGuards.FileKeys folderKeys) {
        this.folderProbe = Objects.requireNonNull(folderProbe, "folderProbe");
        this.folderKeys = Objects.requireNonNull(folderKeys, "folderKeys");
    }

    /**
     * Probes what the file system of {@code location} does with the case of names. The location may be a folder, a file, or a path that does not exist yet: the nearest existing folder at
     * or above it is the one asked.
     *
     * @param location the path whose file system case rule is probed
     * @return the case-sensitivity {@link Verdict}
     */
    public Verdict probe(Path location) {
        return probeRemembered(location, rememberedFolders, folderProbe, folderKeys);
    }

    /**
     * The answer of the probe for the nearest existing folder at or above the location, from {@code remembered} when it has one. A definite answer is kept there; {@code UNKNOWN}
     * is not. {@link NormalizationSensitivity} asks and remembers in the same way.
     */
    static Verdict probeRemembered(Path location, Map<FolderKey, Verdict> remembered, Function<Path, Verdict> folderProbe,
            PathGuards.@Nullable FileKeys keys) {
        Objects.requireNonNull(location, "location");
        Path folder = nearestExistingFolder(location);
        if (folder == null) {
            return Verdict.UNKNOWN;
        }
        FolderKey key = FolderKey.of(folder, keys);
        Verdict known = remembered.get(key);
        if (known != null) {
            return known;
        }
        Verdict verdict = folderProbe.apply(folder);
        if (verdict != Verdict.UNKNOWN) {
            if (remembered.size() >= MAX_REMEMBERED_FOLDERS) {
                remembered.clear();
            }
            remembered.putIfAbsent(key, verdict);
        }
        return verdict;
    }

    /**
     * Returns whether names that differ by case are different entries at {@code location}; {@code false} when that is not known, which is the strict answer for "are these two the same".
     *
     * @param location the path to check
     * @return {@code true} only when the probe definitively reports {@link Verdict#SENSITIVE}
     */
    public boolean distinguishesCase(Path location) {
        return probe(location) == Verdict.SENSITIVE;
    }

    /**
     * The nearest folder at or above {@code location} that exists. Every ask of the case rule starts here, before any answer that is remembered is read, so this is called for each
     * path such a check compares. On the default file system the walk asks {@link java.io.File#isDirectory()}: the same question of the operating system (links followed, as
     * {@link Files#isDirectory(Path, LinkOption...)} does by default), answered with a {@code false} for a name that is not there. {@code Files.isDirectory} reads the attributes
     * and turns a missing name into an exception it then catches (two on Windows: the native error and the {@link java.nio.file.NoSuchFileException} made from it), each with the
     * whole stack of the caller filled in; a walk up from a path that does not exist yet made several of them per ask. Another file system (one in memory, a zip) has no
     * {@code File}, and is asked through {@code Files} as before.
     */
    static @Nullable Path nearestExistingFolder(Path location) {
        Path probe = location.toAbsolutePath().normalize();
        boolean onTheDefaultFileSystem = probe.getFileSystem() == FileSystems.getDefault();
        while (probe != null) {
            if (onTheDefaultFileSystem ? probe.toFile().isDirectory() : Files.isDirectory(probe)) {
                return probe;
            }
            probe = probe.getParent();
        }
        return null;
    }

    private static System.Logger log() {
        return System.getLogger(CaseSensitivity.class.getName());
    }

    private static String keyOf(FileStore store) {
        return store.type() + "|" + store.name() + "|" + store;
    }

    private static @Nullable FileStore storeOf(Path path) {
        try {
            return Files.getFileStore(path);
        } catch (IOException | UnsupportedOperationException | SecurityException unknown) {
            log().log(System.Logger.Level.DEBUG, "No file store ({0})", unknown.getClass().getSimpleName());
            return null;
        }
    }

    static boolean sameVolume(Path folder, Path candidate) {
        FileStore store = storeOf(folder);
        FileStore other = storeOf(candidate);
        if (store == null || other == null) {
            return false;
        }
        // The keys of the stores already found: a second lookup of the same paths could fail between the two and give no store.
        return store.equals(other) || keyOf(store).equals(keyOf(other));
    }

    static Verdict probeFolder(Path folder, String probeFilePrefix) {
        Verdict byEntries = probeByExistingNames(folder);
        if (byEntries != Verdict.UNKNOWN) {
            return byEntries;
        }
        Verdict byFile = probeByProbeFile(folder, probeFilePrefix);
        return byFile != Verdict.UNKNOWN ? byFile : probeByNamesAbove(folder);
    }

    /** Package-private for the tests: the part of the probe that asks the entries of the folder and writes nothing. */
    static Verdict probeByExistingNames(Path folder) {
        return askEntries(folder, CaseSensitivity::askAboutName, log());
    }

    /** The first answer that {@code ask} has for one of the first entries of the folder; {@code UNKNOWN} when none has one or the folder cannot be listed (noted in {@code log}). */
    static Verdict askEntries(Path folder, Function<Path, Verdict> ask, System.Logger log) {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            int looked = 0;
            for (Path entry : entries) {
                if (looked++ >= ENTRIES_LOOKED_AT) {
                    break;
                }
                Verdict verdict = ask.apply(entry);
                if (verdict != Verdict.UNKNOWN) {
                    return verdict;
                }
            }
        } catch (IOException | DirectoryIteratorException | SecurityException unreadable) {
            log.log(System.Logger.Level.DEBUG, "A folder cannot be listed ({0})", unreadable.getClass().getSimpleName());
        }
        return Verdict.UNKNOWN;
    }

    private static Verdict probeByNamesAbove(Path folder) {
        for (Path above = folder; above != null; above = above.getParent()) {
            Verdict verdict = askAboutName(above);
            if (verdict != Verdict.UNKNOWN && sameVolume(folder, above)) {
                return verdict;
            }
        }
        return Verdict.UNKNOWN;
    }

    /** What the name of {@code entry} in another form (another case, another Unicode form) tells: no entry or another one where the forms are kept apart, the same one where they are one. */
    static Verdict compare(Path entry, Path other) throws IOException {
        if (Files.notExists(other, LinkOption.NOFOLLOW_LINKS)) {
            return Verdict.SENSITIVE;
        }
        if (!Files.exists(other, LinkOption.NOFOLLOW_LINKS)) {
            return Verdict.UNKNOWN;
        }
        return Files.isSameFile(entry, other) ? Verdict.INSENSITIVE : Verdict.SENSITIVE;
    }

    /** Asks the file system about one existing entry: is the name with one letter's case changed an entry too, and the same one? */
    private static Verdict askAboutName(Path existing) {
        Path name = existing.getFileName();
        if (name == null) {
            return Verdict.UNKNOWN;
        }
        String toggled = toggleFirstAsciiLetter(name.toString());
        if (toggled == null) {
            return Verdict.UNKNOWN;
        }
        Path sibling = existing.resolveSibling(toggled);
        try {
            if (Files.isSymbolicLink(existing) || Files.isSymbolicLink(sibling)) {
                return Verdict.UNKNOWN;
            }
            return compare(existing, sibling);
        } catch (IOException | SecurityException failed) {
            log().log(System.Logger.Level.DEBUG, "A case probe failed ({0})", failed.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        }
    }

    /** Package-private for the tests: the part of the probe that makes a file in the folder and deletes it again. */
    static Verdict probeByProbeFile(Path folder, String probeFilePrefix) {
        FileTime changed = ProbeFiles.modifiedTime(folder);
        Path created;
        try {
            created = Files.createTempFile(folder, probeFilePrefix, null);
        } catch (IOException | SecurityException | UnsupportedOperationException cannotWrite) {
            log().log(System.Logger.Level.DEBUG, "Cannot create a probe file ({0})", cannotWrite.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        }
        try {
            Path swapped = folder.resolve(created.getFileName().toString().toUpperCase(Locale.ROOT));
            return compare(created, swapped);
        } catch (IOException | SecurityException failed) {
            log().log(System.Logger.Level.DEBUG, "A case probe file failed ({0})", failed.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        } finally {
            try {
                Files.deleteIfExists(created);
            } catch (IOException | SecurityException notDeleted) {
                log().log(System.Logger.Level.WARNING, "A case probe file stays ({0})", notDeleted.getClass().getSimpleName());
            }
            ProbeFiles.restoreModifiedTime(folder, changed);
        }
    }

    private static @Nullable String toggleFirstAsciiLetter(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'a' && c <= 'z') {
                return text.substring(0, i) + Character.toUpperCase(c) + text.substring(i + 1);
            }
            if (c >= 'A' && c <= 'Z') {
                return text.substring(0, i) + Character.toLowerCase(c) + text.substring(i + 1);
            }
        }
        return null;
    }
}
