// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;

/**
 * Whether this JVM can make a file name of a text, for the tests of names that are not ASCII. Where the system keeps names as UTF-16 (Windows) or UTF-8 (macOS) every name can
 * be made; where it keeps them as bytes in the locale's encoding ({@code sun.jnu.encoding}: {@code LANG=C} on Linux has no {@code é}) the JDK refuses the name with
 * {@link InvalidPathException}, and a child JVM given such a name would see another one. The JDK answers for its system, so no system is named here; a test ends with the
 * assumption where the name cannot be made, never by checking another name than the one it means.
 */
public final class MakeableNames {
    private MakeableNames() {
    }

    /**
     * Ends the test (assumption) when this JVM cannot make a file name of {@code name}.
     *
     * @param name candidate file name to check for representability
     */
    public static void assumeMakeable(String name) {
        try {
            assertEquals(name, Path.of(name).toString(), "the JDK keeps the name it accepts");
        } catch (InvalidPathException notANameHere) {
            Assumptions.abort("this machine cannot make a file name of " + name + " (" + System.getProperty("sun.jnu.encoding") + "): " + notANameHere.getMessage());
        }
    }
}
