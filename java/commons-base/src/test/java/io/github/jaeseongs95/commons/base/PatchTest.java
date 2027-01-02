// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A field of an edit that is given, cleared or left out. */
@VeridgerKind("UNIT")
class PatchTest {
    // TODO-CASE a field that is left out keeps its value, one that is set takes the new value, null included
    @Test
    void aPatchKeepsSetsOrClears() {
        assertNull(Patch.<String>absent().orNull());
        assertEquals("x", Patch.set("x").orNull());
        assertNull(Patch.<String>set(null).orNull());
        assertEquals("old", Patch.<String>absent().orElse("old"));
        assertEquals("new", Patch.set("new").orElse("old"));
        assertNull(Patch.<String>set(null).orElse("old"));
        assertFalse(Patch.absent().mentioned());
        assertTrue(Patch.set(null).mentioned());
        assertFalse(Patch.absent().hasValue());
        assertFalse(Patch.set(null).hasValue());
        assertTrue(Patch.set("x").hasValue());
    }

    // TODO-CASE converting a patch converts a value that is set and leaves an absent one absent
    @Test
    void aMappedPatchStaysWhatItIs() {
        assertEquals(Patch.absent(), Patch.<String>absent().map(value -> "never"));
        assertEquals(Patch.set(1), Patch.set("a").map(value -> value == null ? 0 : value.length()));
        assertEquals(Patch.set(0), Patch.<String>set(null).map(value -> value == null ? 0 : value.length()));
    }
}
