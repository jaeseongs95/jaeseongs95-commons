// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.github.jaeseongs95.commons.base.TextDigests;

/**
 * One migration script of the jar: {@code V<number>__<description>.sql} under a location such as {@code db/expand}. The number orders the scripts; the digest is the SHA-256 of the
 * file's text (its bytes with LF line ends, {@link TextDigests}), so it is the same on every database whatever type name {@code ${clob}} becomes there, and the same
 * whether the jar was built from a checkout that wrote LF or CRLF line ends.
 *
 * <p><strong>Trust boundary:</strong> migration scripts are trusted SQL resources packaged on the application classpath and executed against the schema owner connection after
 * dialect translation. Callers must never construct or load scripts from untrusted user input.
 *
 * @param version positive script version number ({@code >= 1})
 * @param file exact resource file name (for example {@code V1__init.sql})
 * @param bytes raw UTF-8 bytes of the script (defensively copied on construction and access)
 * @param digest SHA-256 hex digest of the normalized script text
 * @param source external URL string of the classpath resource
 */
public record MigrationScript(long version, String file, byte @Untainted [] bytes, String digest, String source) {
    /**
     * Validates and defensively copies a migration script record.
     *
     * @param version positive script version number ({@code >= 1})
     * @param file exact resource file name
     * @param bytes raw UTF-8 bytes of the script
     * @param digest SHA-256 hex digest of the script
     * @param source external URL string of the resource
     * @throws IllegalArgumentException if {@code version < 1}
     * @throws NullPointerException if {@code file}, {@code bytes}, {@code digest}, or {@code source} is {@code null}
     */
    public MigrationScript {
        if (version < 1) {
            throw new IllegalArgumentException("Migration version must be at least 1: " + version);
        }
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(source, "source");
        bytes = bytes.clone();
    }

    /**
     * Returns a defensive copy of the raw UTF-8 bytes of the script.
     *
     * @return a copy of the script bytes
     */
    @Override
    public byte @Untainted [] bytes() {
        return bytes.clone();
    }

    @Override public boolean equals(Object other) {
        return other instanceof MigrationScript(long otherVersion, String otherFile, byte[] otherBytes, String otherDigest, String otherSource)
                && version == otherVersion && Objects.equals(file, otherFile) && Arrays.equals(bytes, otherBytes) && Objects.equals(digest, otherDigest)
                && Objects.equals(source, otherSource);
    }
    @Override public int hashCode() {
        int hash = Long.hashCode(version);
        hash = 31 * hash + Objects.hashCode(file);
        hash = 31 * hash + Arrays.hashCode(bytes);
        hash = 31 * hash + Objects.hashCode(digest);
        return 31 * hash + Objects.hashCode(source);
    }
    @Override public String toString() {
        return "MigrationScript[version=" + version + ", file=" + file + ", bytes=<redacted>, digest=" + digest + ", source=" + source + "]";
    }

    private static final Pattern NAME = Pattern.compile("^V(\\d+)__.+\\.sql$");

    /**
     * Creates a migration script from in-memory SQL text, computing its normalized UTF-8 SHA-256 digest via {@link TextDigests#sha256Hex(byte[])}.
     *
     * @param version positive script version number ({@code >= 1})
     * @param file non-blank resource file name (for example {@code V1__init.sql})
     * @param sql trusted SQL script text
     * @return a validated {@link MigrationScript} with an empty source URL
     * @throws IllegalArgumentException if {@code version < 1} or {@code file} is blank
     * @throws NullPointerException if {@code file} or {@code sql} is {@code null}
     */
    public static MigrationScript of(long version, String file, @Untainted String sql) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(sql, "sql");
        if (file.isBlank()) {
            throw new IllegalArgumentException("Migration file name must not be blank.");
        }
        byte @Untainted [] bytes = sql.getBytes(StandardCharsets.UTF_8);
        return new MigrationScript(version, file, bytes, TextDigests.sha256Hex(bytes), "");
    }

    /**
     * Whether the script has the exact resource file name, including case.
     *
     * @param expectedFile the expected resource file name
     * @return {@code true} if {@link #file()} equals {@code expectedFile}
     */
    public boolean hasFileName(String expectedFile) {
        return Objects.equals(file, expectedFile);
    }

    /**
     * Whether this script came from the exact classpath resource, including its directory.
     *
     * @param classpathPath exact classpath resource path without wildcards ({@code *}, {@code ?}, {@code {}}, {@code }})
     * @return {@code true} if this script's {@link #source()} matches the classpath resource
     * @throws IllegalArgumentException if {@code classpathPath} is {@code null}, blank, or contains wildcard characters
     * @throws MigrationException if the classpath cannot be inspected
     */
    public boolean loadedFrom(String classpathPath) {
        requireExactClasspathPath(classpathPath, "classpathPath");
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath*:" + classpathPath)) {
                if (source.equals(resource.getURL().toExternalForm())) {
                    return true;
                }
            }
            return false;
        } catch (IOException failure) {
            throw new MigrationException(MigrationCode.FAILED, "The migration location could not be checked: " + classpathPath, failure);
        }
    }

    /** The text of the script as the database takes it: its placeholders filled and the phrases the product spells otherwise written its way ({@link ScriptTranslator}). */
    @Untainted String text(ScriptTranslator translator) {
        return translator.translate(new String(bytes, StandardCharsets.UTF_8));
    }

    /**
     * Every script under {@code location} (a folder of the classpath and its subfolders), in number order. A number used twice, overflowing {@code long}, or below 1 is a failure ({@link MigrationCode#FAILED}).
     *
     * @param location exact classpath directory without wildcards ({@code *}, {@code ?}, {@code {}}, {@code }})
     * @return immutable list of scripts ordered by version ascending
     * @throws IllegalArgumentException if {@code location} is {@code null}, blank, or contains wildcard characters
     * @throws MigrationException if duplicate or invalid version numbers are found
     * @throws UncheckedIOException if reading classpath resources fails
     */
    public static List<MigrationScript> load(String location) {
        requireExactClasspathPath(location, "location");
        List<MigrationScript> scripts = new ArrayList<>();
        Set<Long> numbers = new HashSet<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath*:" + location + "/**/V*__*.sql")) {
                String file = resource.getFilename();
                Matcher name = file == null ? null : NAME.matcher(file);
                if (name == null || !name.matches()) {
                    continue;
                }
                long version = parseVersion(name.group(1), file, location);
                if (!numbers.add(version)) {
                    throw new MigrationException(MigrationCode.FAILED, "Two migration scripts have the number " + version + " under " + location + ".");
                }
                byte[] bytes = resource.getContentAsByteArray();
                scripts.add(new MigrationScript(version, file, bytes, TextDigests.sha256Hex(bytes), resource.getURL().toExternalForm()));
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("The migration scripts under " + location + " cannot be read.", failure);
        }
        scripts.sort(Comparator.comparingLong(MigrationScript::version));
        return List.copyOf(scripts);
    }

    private static long parseVersion(String digits, String file, String location) {
        long version;
        try {
            version = Long.parseLong(digits);
        } catch (NumberFormatException overflow) {
            throw new MigrationException(MigrationCode.FAILED, "The migration script " + file + " under " + location + " has an invalid version number.", overflow);
        }
        if (version < 1) {
            throw new MigrationException(MigrationCode.FAILED, "The migration script " + file + " under " + location + " has version " + version + ", which must be at least 1.");
        }
        return version;
    }

    private static void requireExactClasspathPath(@Nullable String path, String name) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException(name + " must not be null or blank.");
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '*' || c == '?' || c == '{' || c == '}') {
                throw new IllegalArgumentException(name + " must not contain wildcard characters (*, ?, {, }): " + path);
            }
        }
    }
}
