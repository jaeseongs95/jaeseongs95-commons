// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The one list of the deprecated parts of a contract. */
@VeridgerKind("UNIT")
class DeprecationsTest {
    private enum Kind {
        TOOL, COMMAND, SETTING
    }

    private static Deprecation<Kind> entry(Kind kind, String name, String since, String replacement) {
        return new Deprecation<>(kind, name, StableVersion.parse(since), replacement);
    }

    // TODO-CASE an entry names its part and its replacement and is removed in the next major version
    @Test
    void anEntryIsChecked() {
        assertEquals(16, entry(Kind.TOOL, "old", "15.1.0", "new").removedIn());
        assertEquals(10, entry(Kind.TOOL, "x", "9.4.2", "y").removedIn());
        for (String blank : List.of("", "  ")) {
            assertThrows(IllegalArgumentException.class, () -> entry(Kind.TOOL, "x", "15.1.0", blank));
            assertThrows(IllegalArgumentException.class, () -> entry(Kind.TOOL, blank, "15.1.0", "y"));
        }
    }

    // TODO-CASE the list finds an entry by kind and name, keeps the order and refuses the same part twice
    @Test
    void theListFindsEntries() {
        Deprecation<Kind> tool = entry(Kind.TOOL, "old", "15.1.0", "x");
        Deprecation<Kind> command = entry(Kind.COMMAND, "old", "15.1.0", "y");
        Deprecation<Kind> setting = entry(Kind.SETTING, "app.old.key", "15.1.0", "app.new.key");
        Deprecations<Kind> list = new Deprecations<>(List.of(tool, command, setting));

        assertEquals(Optional.of(tool), list.find(Kind.TOOL, "old"));
        assertEquals(Optional.of(command), list.find(Kind.COMMAND, "old"));
        assertEquals(Optional.empty(), list.find(Kind.SETTING, "old"));
        assertEquals(List.of(setting), list.of(Kind.SETTING));
        assertEquals(List.of(tool, command, setting), list.all());
        assertThrows(IllegalArgumentException.class, () -> new Deprecations<>(List.of(tool, entry(Kind.TOOL, "old", "15.2.0", "z"))));
    }
}
