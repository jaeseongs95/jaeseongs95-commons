// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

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

    static final Pattern NAME = Pattern.compile("V([1-9][0-9]{0,8})__[a-z0-9_]+\\.sql");
    private static final String ALL_ROOTS = "classpath*:";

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

    /**
     * The text of the script with LF line ends, the text the digest is made of.
     *
     * @return the script as UTF-8 text
     */
    public @Untainted String sql() {
        @Untainted String text = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
        return text;
    }

    /**
     * Every script in {@code folder}, a folder of the classpath, and in the folders inside it, in number order. The folders share one numbering. Every file there is a script: one
     * whose name is not {@code V<number>__<name>.sql} (a number from 1 without a leading zero; lower-case letters, digits and underscores) is refused, not passed over.
     *
     * @param resolver finds the resources
     * @param folder a folder without wildcards: a classpath folder, or a location with a prefix of its own such as {@code classpath:} or {@code file:}
     * @return immutable list of scripts ordered by version ascending
     * @throws IllegalArgumentException if {@code folder} is blank or contains wildcard characters
     * @throws MigrationException if a file has no script name ({@link MigrationCode#FILE_NAME}), a number is used twice ({@link MigrationCode#DUPLICATE_VERSION}), or the folder
     *     has no script ({@link MigrationCode#FAILED})
     * @throws UncheckedIOException if reading classpath resources fails
     */
    public static List<MigrationScript> load(ResourcePatternResolver resolver, @Nullable String folder) {
        Objects.requireNonNull(resolver, "resolver");
        if (folder == null) {
            throw new IllegalArgumentException("folder must not be null or blank.");
        }
        requireExactClasspathPath(folder.startsWith(ALL_ROOTS) ? folder.substring(ALL_ROOTS.length()) : folder, "folder");
        String directory = folder.endsWith("/") ? folder : folder + "/";
        String location = directory.indexOf(':') >= 0 ? directory : ALL_ROOTS + directory;
        List<MigrationScript> scripts = new ArrayList<>();
        Map<Long, String> numbers = new HashMap<>();
        try {
            for (Resource resource : resolver.getResources(location + "**/*")) {
                String file = resource.getFilename();
                // A folder is not readable, or is an empty entry without an extension in a jar.
                if (file == null || !resource.isReadable() || resource.contentLength() == 0 && file.indexOf('.') < 0) {
                    continue;
                }
                Matcher name = NAME.matcher(file);
                if (!name.matches()) {
                    throw new MigrationException(MigrationCode.FILE_NAME, "The file " + file + " under " + folder + " is not named V<number>__<name>.sql.",
                            null, file, null, null, null);
                }
                long version = Long.parseLong(name.group(1));
                String first = numbers.putIfAbsent(version, file);
                if (first != null) {
                    throw MigrationException.of(MigrationCode.DUPLICATE_VERSION, "Two migration scripts have the number " + version + " under " + folder + ": "
                            + first + " and " + file + ".", version, file);
                }
                byte[] bytes = resource.getContentAsByteArray();
                scripts.add(new MigrationScript(version, file, bytes, TextDigests.sha256Hex(bytes), resource.getURL().toExternalForm()));
            }
        } catch (FileNotFoundException missing) {
            throw new MigrationException(MigrationCode.FAILED, "There is no folder of migration scripts " + folder + ".", missing);
        } catch (IOException failure) {
            throw new UncheckedIOException("The migration scripts under " + folder + " cannot be read.", failure);
        }
        if (scripts.isEmpty()) {
            throw new MigrationException(MigrationCode.FAILED, "There is no migration script under " + folder + ".");
        }
        scripts.sort(Comparator.comparingLong(MigrationScript::version));
        return List.copyOf(scripts);
    }

    /**
     * The highest script number in {@code folder}: the schema version the scripts make.
     *
     * @param resolver finds the resources
     * @param folder the folder, as {@link #load} takes it
     * @return the highest version
     * @throws MigrationException as {@link #load} does
     */
    public static long latestVersion(ResourcePatternResolver resolver, String folder) {
        return load(resolver, folder).getLast().version();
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
