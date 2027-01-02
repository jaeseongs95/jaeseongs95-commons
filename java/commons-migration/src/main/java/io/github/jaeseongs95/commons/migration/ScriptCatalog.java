// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.TextDigests;

/**
 * The scripts inside a jar that is not run, for the question an update asks before it installs one: does the next jar only append to the scripts of the installed one?
 */
public final class ScriptCatalog {
    private ScriptCatalog() {
    }

    /**
     * Every script in {@code folder} of the jar and in the folders inside it, in number order, with the names and digests that {@link MigrationScript#load} gives, numbered 1, 2,
     * 3 ... without a gap. The stream is read to its end and not closed.
     *
     * @param jar the entries of the jar
     * @param folder the folder of the scripts inside the jar, for example {@code db/main}
     * @param maxBytes the largest script that is read
     * @return immutable list of scripts ordered by version ascending; the source of each is its entry name
     * @throws IOException when the jar cannot be read
     * @throws MigrationException when a file has no script name ({@link MigrationCode#FILE_NAME}), a number is used twice ({@link MigrationCode#DUPLICATE_VERSION}) or left out
     *     ({@link MigrationCode#GAP}), or a script is larger than {@code maxBytes} or the folder has none ({@link MigrationCode#FAILED})
     * @throws IllegalArgumentException if {@code folder} is blank or {@code maxBytes} is not between 1 and {@code Integer.MAX_VALUE - 1}
     */
    public static List<MigrationScript> read(ZipInputStream jar, String folder, int maxBytes) throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(folder, "folder");
        if (folder.isBlank()) {
            throw new IllegalArgumentException("folder must not be blank.");
        }
        if (maxBytes < 1 || maxBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxBytes must be between 1 and " + (Integer.MAX_VALUE - 1) + ": " + maxBytes);
        }
        String prefix = folder.endsWith("/") ? folder : folder + "/";
        Map<Long, MigrationScript> scripts = new TreeMap<>();
        for (@Nullable ZipEntry entry = jar.getNextEntry(); entry != null; entry = jar.getNextEntry()) {
            String path = entry.getName();
            if (entry.isDirectory() || !path.startsWith(prefix)) {
                continue;
            }
            String file = path.substring(path.lastIndexOf('/') + 1);
            byte[] bytes = jar.readNBytes(maxBytes + 1);
            if (bytes.length == 0 && file.indexOf('.') < 0) {
                continue;
            }
            Matcher name = MigrationScript.NAME.matcher(file);
            if (!name.matches()) {
                throw new MigrationException(MigrationCode.FILE_NAME, "The file " + file + " under " + folder + " is not named V<number>__<name>.sql.",
                        null, file, null, null, null);
            }
            long version = Long.parseLong(name.group(1));
            if (bytes.length > maxBytes) {
                throw MigrationException.of(MigrationCode.FAILED, "The script " + file + " under " + folder + " is larger than " + maxBytes + " bytes.", version, file);
            }
            @Nullable MigrationScript first = scripts.putIfAbsent(version, new MigrationScript(version, file, bytes, TextDigests.sha256Hex(bytes), path));
            if (first != null) {
                throw MigrationException.of(MigrationCode.DUPLICATE_VERSION, "Two migration scripts have the number " + version + " under " + folder + ": " + first.file()
                        + " and " + file + ".", version, file);
            }
        }
        if (scripts.isEmpty()) {
            throw new MigrationException(MigrationCode.FAILED, "There is no migration script under " + folder + ".");
        }
        long expected = 1;
        for (MigrationScript script : scripts.values()) {
            if (script.version() != expected) {
                throw MigrationException.related(MigrationCode.GAP, "The scripts under " + folder + " are not numbered one after the other: the number " + expected
                        + " is expected next and " + script.file() + " has " + script.version() + ".", script.version(), script.file(), expected);
            }
            expected++;
        }
        return List.copyOf(scripts.values());
    }

    /**
     * Whether {@code next} holds every script of {@code shipped} unchanged, in the same place, and perhaps more after them.
     *
     * @param shipped the scripts of the installed jar
     * @param next the scripts of the next one
     * @return {@code true} when scripts are appended, {@code false} when the two are the same
     * @throws MigrationException when a shipped script is gone ({@link MigrationCode#MISSING}), or has another name or text, or a new one stands before it
     *     ({@link MigrationCode#CHANGED})
     */
    public static boolean extendsBy(List<MigrationScript> shipped, List<MigrationScript> next) {
        List<MigrationScript> before = inOrder(shipped);
        List<MigrationScript> after = inOrder(next);
        for (int i = 0; i < before.size(); i++) {
            MigrationScript old = before.get(i);
            if (i >= after.size() || after.get(i).version() > old.version()) {
                throw MigrationException.of(MigrationCode.MISSING, "The shipped script " + old.file() + " is not there any more.", old.version(), old.file());
            }
            MigrationScript now = after.get(i);
            if (now.version() != old.version() || !now.file().equals(old.file()) || !now.digest().equals(old.digest())) {
                throw new MigrationException(MigrationCode.CHANGED, "The shipped script " + old.file() + " is not the same any more.", old.version(), old.file(), old.digest(),
                        now.digest(), null);
            }
        }
        return after.size() > before.size();
    }

    private static List<MigrationScript> inOrder(List<MigrationScript> scripts) {
        List<MigrationScript> ordered = new ArrayList<>(scripts);
        ordered.sort(Comparator.comparingLong(MigrationScript::version));
        return ordered;
    }
}
