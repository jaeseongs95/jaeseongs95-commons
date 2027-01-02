// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** A release version or tag has one text, and versions are ordered by their numbers. */
@VeridgerKind("UNIT")
class StableVersionTest {
    // TODO-CASE Release versions are ordered by their numbers, up to nine digits a part.
    @Test
    void releaseVersionsAreOrderedByTheirNumbers() {
        assertTrue(StableVersion.parse("1.10.0").compareTo(StableVersion.parse("1.9.9")) > 0);
        assertTrue(StableVersion.parse("2.0.0").compareTo(StableVersion.parse("1.99.99")) > 0);
        assertTrue(StableVersion.parse("1.2.3").compareTo(StableVersion.parse("1.2.4")) < 0);
        assertEquals(0, StableVersion.parse("1.2.3").compareTo(StableVersion.parse("1.2.3")));
        assertTrue(StableVersion.parse("999999999.0.0").compareTo(StableVersion.parse("9.0.0")) > 0);
        assertEquals("999999999.0.10", StableVersion.parse("999999999.0.10").toString());
        assertThrows(IllegalArgumentException.class, () -> StableVersion.parse("99999999999999999999.0.0"));
    }

    // TODO-CASE A part that is negative or has ten digits makes no version.
    @Test
    void aPartOutOfRangeMakesNoVersion() {
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(1_000_000_000, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(0, 1_000_000_000, 0));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(0, 0, 1_000_000_000));
    }

    // TODO-CASE A canonical version is read and written back unchanged.
    @ParameterizedTest
    @ValueSource(strings = {"0.0.0", "15.0.0", "15.2.13", "12.34.56", "999999999.999999999.999999999"})
    void canonicalVersionsRoundTrip(String text) {
        StableVersion version = StableVersion.tryParse(text).orElseThrow();

        assertEquals(text, version.toString());
        assertEquals(version, StableVersion.parse(text));
        assertTrue(StableVersion.accepts(text));
    }

    // TODO-CASE Any other text is no release version: a missing or extra part, a prefix or suffix, a leading zero, white space, a sign or a digit that is not ASCII.
    @ParameterizedTest
    @ValueSource(strings = {"", "1", "1.2", "15", "15.0", "1.2.3.4", "01.2.3", "1.02.3", "1.2.03", "v1.2.3", "1.2.3-rc.1", "1.2.3+build", " 1.2.3", "1.2.3 ", "1.2.3\n",
            "-1.2.3", "1a.0.0", "1000000000.0.0", "１５.0.0", "15..0", "V4.1.0", "nightly"})
    void anyOtherTextIsNoReleaseVersion(String text) {
        assertFalse(StableVersion.accepts(text));
        assertTrue(StableVersion.tryParse(text).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> StableVersion.parse(text));
    }

    // TODO-CASE No text and a text longer than any version are no version.
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "1.1.1111111111111111111111111111111111111111")
    void nullAndALongTextAreNoVersion(String text) {
        assertFalse(StableVersion.accepts(text));
        assertEquals(Optional.empty(), StableVersion.tryParse(text));
        assertEquals(Optional.empty(), StableVersion.tryParseTag(text));
    }

    // TODO-CASE A release tag may have a v before its version.
    @ParameterizedTest
    @ValueSource(strings = {"v0.0.1", "v18.0.0", "v10.20.30", "v1.2.999999999"})
    void aTagIsReadAsItsVersion(String tag) {
        assertEquals(tag, "v" + StableVersion.tryParseTag(tag).orElseThrow());
        assertEquals(StableVersion.tryParseTag(tag), StableVersion.tryParseTag(tag.substring(1)));
    }

    // TODO-CASE A malformed tag is no version.
    @ParameterizedTest
    @ValueSource(strings = {"v1..2.3", "v1.2", "v1.2.3.4", "v.1.2.3", "v1.2.3.", "v1.2.3-rc1", "v4.1.0+build.1", "v01.2.3", "v1.02.3", "v1.2.03", "V1.2.3", "v1.2.1000000000",
            "v1.2.2147483647", "v1.2.99999999999", "v999999999999.0.0", "v1.2.٣", " v1.2.3", "v1.2.3 ", "v+1.2.3", "v.2.3", "v1.2.", "v1..3", "vv1.2.3", "v"})
    void aMalformedTagIsNoVersion(String tag) {
        assertEquals(Optional.empty(), StableVersion.tryParseTag(tag));
    }

    // TODO-CASE A later version is newer, and only a greater major number is a major upgrade.
    @Test
    void newerAndMajorUpgrade() {
        StableVersion base = new StableVersion(4, 1, 2);

        assertTrue(new StableVersion(4, 1, 3).isNewerThan(base));
        assertTrue(new StableVersion(4, 2, 0).isNewerThan(base));
        assertTrue(new StableVersion(5, 0, 0).isNewerThan(base));
        assertFalse(new StableVersion(4, 1, 2).isNewerThan(base));
        assertFalse(new StableVersion(4, 1, 1).isNewerThan(base));
        assertFalse(new StableVersion(4, 0, 9).isNewerThan(base));
        assertTrue(new StableVersion(5, 0, 0).isMajorUpgradeFrom(base));
        assertFalse(new StableVersion(4, 9, 9).isMajorUpgradeFrom(base));
        assertTrue(new StableVersion(3, 9, 9).compareTo(base) < 0);
    }
}
