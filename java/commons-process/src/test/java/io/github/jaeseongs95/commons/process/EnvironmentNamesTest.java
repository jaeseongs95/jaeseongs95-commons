// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The case rule of a variable's name is measured on the system, and one lookup follows it. */
@VeridgerKind("UNIT")
class EnvironmentNamesTest {
    /** A system that ignores case: it finds a name under any capitalization. */
    private static Function<String, String> ignoring(Map<String, String> environment) {
        Map<String, String> folded = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        folded.putAll(environment);
        return folded::get;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0838")
    void aSystemThatFindsANameUnderAnotherCapitalizationIgnoresCase() {
        Map<String, String> environment = Map.of("Path", "C:\\bin", "SystemRoot", "C:\\Windows");
        assertTrue(EnvironmentNames.ignoresCase(environment, ignoring(environment)));
        Map<String, String> lower = Map.of("path", "/bin");
        assertTrue(EnvironmentNames.ignoresCase(lower, ignoring(lower)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0839")
    void aSystemThatFindsANameOnlyAsWrittenCountsCase() {
        Map<String, String> environment = Map.of("PATH", "/bin", "HOME", "/home/user");
        assertFalse(EnvironmentNames.ignoresCase(environment, environment::get));
        Map<String, String> lower = Map.of("path", "/bin");
        assertFalse(EnvironmentNames.ignoresCase(lower, lower::get));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0840")
    void aNameThatIsAnotherVariableUnderTheOtherCapitalizationCannotTell() {
        // path and PATH are both there, so asking for the swapped spelling would only find the other variable; the next name decides
        Map<String, String> environment = Map.of("PATH", "/bin", "path", "/other", "Zone", "x");
        assertFalse(EnvironmentNames.ignoresCase(environment, environment::get), "Zone is found only as written");
        assertTrue(EnvironmentNames.ignoresCase(environment, ignoring(environment)), "Zone swapped is zONE");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0841")
    void anEnvironmentWithNoNameThatHasALetterCannotTellAndIsTakenAsCountingCase() {
        assertFalse(EnvironmentNames.ignoresCase(Map.of(), _ -> "found"));
        assertFalse(EnvironmentNames.ignoresCase(Map.of("123", "x", "_", "y"), _ -> "found"));
        Map<String, String> withNullKey = new HashMap<>();
        withNullKey.put(null, "ignored");
        withNullKey.put("Path", "C:\\bin");
        assertTrue(EnvironmentNames.ignoresCase(withNullKey, ignoring(Map.of("Path", "C:\\bin"))));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0842")
    void findTakesTheExactSpellingFirstThenAnyOtherOnlyWhereCaseIsIgnored() {
        Map<String, String> both = new HashMap<>(Map.of("Path", "other", "PATH", "exact", "path", "lowest"));
        assertEquals(Optional.of(Map.entry("PATH", "exact")), EnvironmentNames.find(both, "PATH", true));
        assertEquals(Optional.of(Map.entry("PATH", "exact")), EnvironmentNames.find(both, "PATH", false));
        Map<String, String> others = Map.of("Path", "b", "path", "a");
        assertEquals(Optional.of(Map.entry("Path", "b")), EnvironmentNames.find(others, "PATH", true), "the first by its characters: uppercase sorts before lowercase");
        assertEquals(Optional.empty(), EnvironmentNames.find(others, "PATH", false));
        assertEquals(Optional.empty(), EnvironmentNames.find(Map.of(), "PATH", true));
        Map<String, String> withNull = new HashMap<>();
        withNull.put(null, "ignored");
        withNull.put("Path", null);
        assertEquals(Optional.empty(), EnvironmentNames.find(withNull, "PATH", true));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0843")
    void aVariableOfThisSystemIsFoundUnderTheSpellingsTheSystemFindsItUnder() {
        String path = System.getenv().keySet().stream().filter(name -> name.equalsIgnoreCase("PATH")).findFirst().orElseThrow();
        for (String spelling : List.of(path, path.toLowerCase(Locale.ROOT), path.toUpperCase(Locale.ROOT))) {
            assertEquals(Optional.ofNullable(System.getenv(spelling)), EnvironmentNames.value(System.getenv(), spelling), spelling);
        }
    }

    /** The JDK's own lookup of a variable by name is the other witness: it finds one under another letter case exactly where the system ignores case. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0844")
    void theRuleIsTheOneTheSystemFollowsForItsOwnVariables() {
        assertEquals(System.getenv("pAtH") != null, EnvironmentNames.hostIgnoresCase());
    }
}
