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

import org.checkerframework.checker.tainting.qual.Untainted;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.github.jaeseongs95.commons.crypto.TextDigests;

/**
 * One migration script of the jar: {@code V<number>__<description>.sql} under a location such as {@code db/expand}. The number orders the scripts; the digest is the SHA-256 of the
 * file's text (its bytes with LF line ends, {@link TextDigests}), so it is the same on every database whatever type name {@code ${long_text}} becomes there, and the same
 * whether the jar was built from a checkout that wrote LF or CRLF line ends.
 */
public record MigrationScript(long version, String file, byte[] bytes, String digest, String source) {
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
    @Override public @NonNull String toString() {
        return "MigrationScript[version=" + version + ", file=" + file + ", bytes=" + (bytes == null ? "null" : "<redacted>")
                + ", digest=" + digest + ", source=" + source + "]";
    }

    private static final Pattern NAME = Pattern.compile("^V(\\d+)__.+\\.sql$");

    /** Whether the script has the exact resource file name, including case. */
    public boolean hasFileName(String expectedFile) {
        return Objects.equals(file, expectedFile);
    }

    /** Whether this script came from the exact classpath resource, including its directory. */
    public boolean loadedFrom(String classpathPath) {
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

    /** Every script under {@code location} (a folder of the classpath and its subfolders), in number order. A number used twice is a failure ({@link MigrationCode#FAILED}). */
    public static List<MigrationScript> load(String location) {
        List<MigrationScript> scripts = new ArrayList<>();
        Set<Long> numbers = new HashSet<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath*:" + location + "/**/V*__*.sql")) {
                String file = resource.getFilename();
                Matcher name = file == null ? null : NAME.matcher(file);
                if (name == null || !name.matches()) {
                    continue;
                }
                long version = Long.parseLong(name.group(1));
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
}
