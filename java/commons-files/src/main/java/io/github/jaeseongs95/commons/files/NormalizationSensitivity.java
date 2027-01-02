// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import io.github.jaeseongs95.commons.files.CaseSensitivity.Verdict;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * Whether a folder tells the two Unicode spellings of one name apart: {@code é} as one character (NFC) or as {@code e} and a combining accent (NFD), and the Hangul syllable
 * {@code 한} against its three jamo. A macOS volume reads them as one name and hands names back in a form of its own, and so does a case-folding folder of a Linux volume, while
 * the folder beside it keeps both spellings as two entries. The JDK does not say, and the answer is not a fact of the operating system's name or of the volume, so it is found the
 * way {@link CaseSensitivity} finds the case rule: by asking the folder. An entry is looked up again by its name written in the other form. Either the file system has that name
 * too and it is the same entry (it reads the two forms as one), or it does not (it keeps them apart).
 *
 * <p>What is asked, in order, and stops at the first answer: (1) an entry of the folder itself whose name changes between the two forms, which writes nothing; (2) when none has
 * such a letter, a file of a name that this probe makes, created in the folder and deleted again; (3) only when no file can be made there, the folder's own name and its
 * ancestors' names on the same volume. A name that no letter of the system's encoding can spell (a C locale on Linux cannot write {@code é}) gives no answer.
 *
 * <p>A probe that cannot answer is {@link Verdict#UNKNOWN}, never a guess, and it is not remembered, so a later call may answer. {@link #distinguishesForms(Path)} reads {@code UNKNOWN} as
 * "does not distinguish", the conservative default when checking whether two names might collide. A definite answer is remembered for the folder, so a folder is probed once, not once per call.
 */
public final class NormalizationSensitivity {
    /** A letter that is one character in NFC and two in NFD: {@code é} (U+00E9) against {@code e} and U+0301. */
    private static final String PROBE_LETTER = "é";

    private final Map<CaseSensitivity.FolderKey, Verdict> remembered = new ConcurrentHashMap<>();
    private final Function<Path, Verdict> folderProbe;
    private final PathGuards.@Nullable FileKeys folderKeys;

    /**
     * A probe with a memory of its own. A program keeps one instance for its whole run, so that each folder is asked once.
     *
     * @param probeFilePrefix the start of the name of the file that the probe makes (and deletes again) in a folder that has no name to ask about (at least 3 characters; no {@code /}, {@code \}, {@code ..}, or NUL)
     * @throws NullPointerException when {@code probeFilePrefix} is {@code null}
     * @throws IllegalArgumentException when {@code probeFilePrefix} is shorter than 3 characters or contains {@code /}, {@code \}, {@code ..}, or NUL
     */
    public NormalizationSensitivity(String probeFilePrefix) {
        String prefix = ProbeFiles.validatePrefix(probeFilePrefix);
        this.folderProbe = folder -> probeFolder(folder, prefix);
        this.folderKeys = null;
    }

    /**
     * As {@link #NormalizationSensitivity(String)}, telling a folder from one made anew under its name by {@code folderKeys}, for a file system that gives no file key.
     *
     * @param probeFilePrefix the start of the name of the probe file, as for {@link #NormalizationSensitivity(String)}
     * @param folderKeys the identity of a folder; where it answers {@code null} the folder is told apart as without it
     * @throws NullPointerException when an argument is {@code null}
     * @throws IllegalArgumentException when the prefix is not usable
     */
    public NormalizationSensitivity(String probeFilePrefix, PathGuards.FileKeys folderKeys) {
        String prefix = ProbeFiles.validatePrefix(probeFilePrefix);
        this.folderProbe = folder -> probeFolder(folder, prefix);
        this.folderKeys = Objects.requireNonNull(folderKeys, "folderKeys");
    }

    /** For the tests: what one folder's file system is asked with is given. */
    NormalizationSensitivity(Function<Path, Verdict> folderProbe) {
        this.folderProbe = Objects.requireNonNull(folderProbe, "folderProbe");
        this.folderKeys = null;
    }

    /**
     * Probes what the file system of {@code location} does with the two spellings of a name. The location may be a folder, a file, or a path that does not exist yet: the nearest existing folder at
     * or above it is the one asked.
     *
     * @param location the path whose file system normalization rule is probed
     * @return the normalization-sensitivity {@link Verdict}
     */
    public Verdict probe(Path location) {
        return CaseSensitivity.probeRemembered(location, remembered, folderProbe, folderKeys);
    }

    /**
     * Returns whether the two spellings of a name are different entries at {@code location}; {@code false} when that is not known, which is the strict answer for "are these two the same".
     *
     * @param location the path to check
     * @return {@code true} only when the probe definitively reports {@link Verdict#SENSITIVE}
     */
    public boolean distinguishesForms(Path location) {
        return probe(location) == Verdict.SENSITIVE;
    }

    /**
     * Returns {@code text} normalized to Unicode NFC, the canonical key form where the file system equates NFC and NFD.
     *
     * @param text the text to normalize
     * @return {@code text} in NFC form
     */
    public static String composed(String text) {
        return Normalizer.isNormalized(text, Normalizer.Form.NFC) ? text : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    /**
     * Returns whether {@code text} contains only ASCII characters (code units below {@code 0x80}), for which NFC and NFD are identical.
     *
     * @param text the text to inspect
     * @return {@code true} when every character in {@code text} is ASCII
     */
    public static boolean isAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) >= 0x80) {
                return false;
            }
        }
        return true;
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
        return CaseSensitivity.askEntries(folder, NormalizationSensitivity::askAboutName, log());
    }

    private static Verdict probeByNamesAbove(Path folder) {
        for (Path above = folder; above != null; above = above.getParent()) {
            Verdict verdict = askAboutName(above);
            if (verdict != Verdict.UNKNOWN && CaseSensitivity.sameVolume(folder, above)) {
                return verdict;
            }
        }
        return Verdict.UNKNOWN;
    }

    /** Asks the file system about one existing entry: is the name in its other form an entry too, and the same one? */
    private static Verdict askAboutName(Path existing) {
        Path name = existing.getFileName();
        if (name == null) {
            return Verdict.UNKNOWN;
        }
        String other = otherForm(name.toString());
        if (other == null) {
            return Verdict.UNKNOWN;
        }
        try {
            Path sibling = existing.resolveSibling(other);
            if (Files.isSymbolicLink(existing) || Files.isSymbolicLink(sibling)) {
                return Verdict.UNKNOWN;
            }
            return CaseSensitivity.compare(existing, sibling);
        } catch (InvalidPathException | IOException | SecurityException failed) {
            log().log(System.Logger.Level.DEBUG, "A normalization probe failed ({0})", failed.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        }
    }

    /**
     * Package-private for the tests: the part of the probe that makes a file in the folder and deletes it again. The file is named with a letter that has two spellings; a file system that
     * keeps both answers for the second spelling that there is no such name, one that reads them as one answers with the file it just made.
     */
    static Verdict probeByProbeFile(Path folder, String probeFilePrefix) {
        FileTime changed = ProbeFiles.modifiedTime(folder);
        Path created;
        try {
            created = Files.createTempFile(folder, probeFilePrefix, PROBE_LETTER);
        } catch (InvalidPathException | IOException | SecurityException | UnsupportedOperationException cannotWrite) {
            log().log(System.Logger.Level.DEBUG, "Cannot create a normalization probe file ({0})", cannotWrite.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        }
        try {
            return CaseSensitivity.compare(created, folder.resolve(Normalizer.normalize(created.getFileName().toString(), Normalizer.Form.NFD)));
        } catch (InvalidPathException | IOException | SecurityException failed) {
            log().log(System.Logger.Level.DEBUG, "A normalization probe file failed ({0})", failed.getClass().getSimpleName());
            return Verdict.UNKNOWN;
        } finally {
            try {
                Files.deleteIfExists(created);
            } catch (IOException | SecurityException notDeleted) {
                log().log(System.Logger.Level.WARNING, "A normalization probe file stays ({0})", notDeleted.getClass().getSimpleName());
            }
            ProbeFiles.restoreModifiedTime(folder, changed);
        }
    }

    /** The name in the other of its two forms; null when it is the same in both (no letter of it has two spellings). A name that is neither form is read as the form it is not. */
    static @Nullable String otherForm(String name) {
        if (isAscii(name)) {
            return null;
        }
        String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
        String decomposed = Normalizer.normalize(name, Normalizer.Form.NFD);
        if (composed.equals(decomposed)) {
            return null;
        }
        return name.equals(composed) ? decomposed : composed;
    }

    private static System.Logger log() {
        return System.getLogger(NormalizationSensitivity.class.getName());
    }
}
