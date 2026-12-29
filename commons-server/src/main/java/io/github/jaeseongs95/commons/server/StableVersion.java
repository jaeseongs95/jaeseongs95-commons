// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A release version {@code major.minor.patch}, compared numerically.
 *
 * @param major non-negative major version number
 * @param minor non-negative minor version number
 * @param patch non-negative patch version number
 */
public record StableVersion(BigInteger major, BigInteger minor, BigInteger patch) implements Comparable<StableVersion> {
    private static final Pattern STABLE = Pattern.compile("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$");
    private static final Comparator<StableVersion> ORDER = Comparator.comparing(StableVersion::major).thenComparing(StableVersion::minor).thenComparing(StableVersion::patch);

    /**
     * Validates that all version components are non-null and non-negative.
     *
     * @throws NullPointerException when {@code major}, {@code minor}, or {@code patch} is null
     * @throws IllegalArgumentException when {@code major}, {@code minor}, or {@code patch} is negative
     */
    public StableVersion {
        requireNonNegative(major, "major");
        requireNonNegative(minor, "minor");
        requireNonNegative(patch, "patch");
    }

    private static void requireNonNegative(BigInteger value, String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    /**
     * Creates a version from a regex match whose capturing groups 1 to 3 are the major, minor, and patch numbers.
     *
     * @param parts a matched {@link Matcher} with at least three numeric capturing groups
     * @return the parsed {@link StableVersion}
     * @throws NullPointerException when {@code parts} is null
     */
    public static StableVersion of(Matcher parts) {
        Objects.requireNonNull(parts, "parts");
        return new StableVersion(new BigInteger(parts.group(1)), new BigInteger(parts.group(2)), new BigInteger(parts.group(3)));
    }

    /**
     * Whether {@code text} matches the stable {@code major.minor.patch} format without leading zeros.
     *
     * @param text the candidate version text
     * @return {@code true} if {@code text} is a valid release version
     * @throws NullPointerException when {@code text} is null
     */
    public static boolean accepts(String text) {
        Objects.requireNonNull(text, "text");
        return STABLE.matcher(text).matches();
    }

    /**
     * Parses a release version, returning empty when the text does not match the release format.
     *
     * @param text the candidate version text
     * @return the parsed version, or empty if invalid
     * @throws NullPointerException when {@code text} is null
     */
    public static Optional<StableVersion> tryParse(String text) {
        Objects.requireNonNull(text, "text");
        Matcher parts = STABLE.matcher(text);
        return parts.matches() ? Optional.of(of(parts)) : Optional.empty();
    }

    /**
     * Parses a release version, refusing any other text with an {@link IllegalArgumentException}.
     *
     * @param text the version text
     * @return the parsed version
     * @throws NullPointerException when {@code text} is null
     * @throws IllegalArgumentException when {@code text} does not match the release version format
     */
    public static StableVersion parse(String text) {
        return tryParse(text).orElseThrow(() -> new IllegalArgumentException("Not a release version: " + text));
    }

    @Override
    public int compareTo(StableVersion other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch;
    }
}
