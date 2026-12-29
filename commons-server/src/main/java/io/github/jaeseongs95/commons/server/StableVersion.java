// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NonNull;

/** A release version {@code major.minor.patch}, compared numerically. */
public record StableVersion(BigInteger major, BigInteger minor, BigInteger patch) implements Comparable<StableVersion> {
    private static final Pattern STABLE = Pattern.compile("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$");
    private static final Comparator<StableVersion> ORDER = Comparator.comparing(StableVersion::major).thenComparing(StableVersion::minor).thenComparing(StableVersion::patch);

    /** The version of a match whose groups 1 to 3 are the major, minor and patch numbers. */
    public static StableVersion of(Matcher parts) {
        return new StableVersion(new BigInteger(parts.group(1)), new BigInteger(parts.group(2)), new BigInteger(parts.group(3)));
    }

    /** Whether the text is a release version. */
    public static boolean accepts(String text) {
        return STABLE.matcher(text).matches();
    }

    /** Parses a release version, returning empty when the text does not match the release format. */
    public static Optional<StableVersion> tryParse(String text) {
        Matcher parts = STABLE.matcher(text);
        return parts.matches() ? Optional.of(of(parts)) : Optional.empty();
    }

    /** Parses a release version, refusing any other text with an {@link IllegalArgumentException}. */
    public static StableVersion parse(String text) {
        return tryParse(text).orElseThrow(() -> new IllegalArgumentException("Not a release version: " + text));
    }

    @Override
    public int compareTo(@NonNull StableVersion other) {
        return ORDER.compare(this, other);
    }

    @Override
    public @NonNull String toString() {
        return major + "." + minor + "." + patch;
    }
}
