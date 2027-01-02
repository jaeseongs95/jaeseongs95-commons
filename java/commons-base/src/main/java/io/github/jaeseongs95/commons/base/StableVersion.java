// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * A release version {@code major.minor.patch} (Semantic Versioning 2.0.0, without pre-release or build parts), compared numerically. A number of its text has ASCII digits,
 * no leading zero, so that one version has one text, and at most nine digits, so that it fits an {@code int}; nothing stands before or after it. A release tag may put a
 * {@code v} before it, which only {@link #tryParseTag} reads. Which versions work together is the product's rule, not this class's.
 *
 * @param major the major version number, 0 to 999999999
 * @param minor the minor version number, 0 to 999999999
 * @param patch the patch version number, 0 to 999999999
 */
public record StableVersion(int major, int minor, int patch) implements Comparable<StableVersion> {
    private static final int LARGEST_PART = 999_999_999;
    /** No version or tag is longer, so a longer text is refused before it is matched. */
    private static final int MAX_LENGTH = 32;
    private static final String NUMBER = "(0|[1-9][0-9]{0,8})";
    private static final Pattern FORM = Pattern.compile(NUMBER + "\\." + NUMBER + "\\." + NUMBER);
    private static final Comparator<StableVersion> ORDER = Comparator.comparingInt(StableVersion::major).thenComparingInt(StableVersion::minor).thenComparingInt(StableVersion::patch);

    /**
     * Validates that every part is one that a version text can have.
     *
     * @throws IllegalArgumentException when a part is negative or has more than nine digits
     */
    public StableVersion {
        requirePart(major, "major");
        requirePart(minor, "minor");
        requirePart(patch, "patch");
    }

    private static void requirePart(int value, String name) {
        if (value < 0 || value > LARGEST_PART) {
            throw new IllegalArgumentException(name + " must be 0 to " + LARGEST_PART + ": " + value);
        }
    }

    /**
     * Whether {@code text} is a release version.
     *
     * @param text the candidate version text, or {@code null}
     * @return {@code true} if {@link #tryParse} reads it
     */
    public static boolean accepts(@Nullable String text) {
        return tryParse(text).isPresent();
    }

    /**
     * Parses a release version.
     *
     * @param text the candidate version text, or {@code null}
     * @return the parsed version, or empty when the text is not one
     */
    public static Optional<StableVersion> tryParse(@Nullable String text) {
        if (text == null || text.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        Matcher parts = FORM.matcher(text);
        if (!parts.matches()) {
            return Optional.empty();
        }
        return Optional.of(new StableVersion(Integer.parseInt(parts.group(1)), Integer.parseInt(parts.group(2)), Integer.parseInt(parts.group(3))));
    }

    /**
     * Parses a release tag or version: {@code v1.2.3} or {@code 1.2.3}.
     *
     * @param tag the candidate tag, or {@code null}
     * @return the parsed version, or empty when the text is neither
     */
    public static Optional<StableVersion> tryParseTag(@Nullable String tag) {
        return tryParse(tag != null && tag.startsWith("v") ? tag.substring(1) : tag);
    }

    /**
     * Parses a release version, refusing any other text with an {@link IllegalArgumentException}.
     *
     * @param text the version text
     * @return the parsed version
     * @throws NullPointerException when {@code text} is null
     * @throws IllegalArgumentException when {@code text} is not a release version
     */
    public static StableVersion parse(String text) {
        Objects.requireNonNull(text, "text");
        return tryParse(text).orElseThrow(() -> new IllegalArgumentException("Not a release version: " + text));
    }

    /**
     * Whether this version is later than another.
     *
     * @param other the version to compare with
     * @return {@code true} if this one is greater
     * @throws NullPointerException when {@code other} is null
     */
    public boolean isNewerThan(StableVersion other) {
        return compareTo(other) > 0;
    }

    /**
     * Whether going from another version to this one raises the major number.
     *
     * @param other the version gone from
     * @return {@code true} if this major number is greater
     * @throws NullPointerException when {@code other} is null
     */
    public boolean isMajorUpgradeFrom(StableVersion other) {
        return major > other.major;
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
