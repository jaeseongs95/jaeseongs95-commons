// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * A link whose target does not exist is still a link: a write operation through it creates the target. The place of a path through such a link is where the link leads; a link whose
 * target cannot be read is a place no rule names, which the key says with a {@code ..} that every check reads as no known place.
 */
@VeridgerKind("UNIT")
class KernelPathsTest {
    @TempDir
    Path temp;

    @Test
    @VeridgerCase("CF-TC-UNIT-0641")
    void aPathThroughALinkWhoseTargetIsMissingIsWhereTheLinkLeads() throws IOException {
        Path ws = Files.createDirectories(temp.resolve("ws"));
        Path outside = Files.createDirectories(temp.resolve("outside"));
        LinkFixtures.symbolicLink(ws.resolve("l"), outside.resolve("evil"));
        assertTrue(Files.exists(ws.resolve("l"), LinkOption.NOFOLLOW_LINKS) && !Files.exists(ws.resolve("l")), "the link is there and its target is not");
        assertEquals(outside.toRealPath().resolve("evil"), KernelPaths.physical(ws.resolve("l")));
        assertEquals(outside.toRealPath().resolve("evil").resolve("f"), KernelPaths.physical(ws.resolve("l").resolve("f")));
        assertFalse(KernelPaths.physical(ws.resolve("l")).startsWith(ws.toRealPath()));
        // A target given relative to the link's folder, and a chain of two missing ones.
        LinkFixtures.symbolicLink(ws.resolve("r"), Path.of("..", "outside", "evil2"));
        assertEquals(outside.toRealPath().resolve("evil2"), KernelPaths.physical(ws.resolve("r")));
        LinkFixtures.symbolicLink(ws.resolve("chain"), ws.resolve("l"));
        assertEquals(outside.toRealPath().resolve("evil"), KernelPaths.physical(ws.resolve("chain")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0642")
    void aLinkThatLeadsToItselfIsNoKnownPlace() throws IOException {
        Path ws = Files.createDirectories(temp.resolve("ws"));
        // Two folder links that lead to each other: symbolic links, or junctions where the account may make no symbolic link (the JDK reads no target of a junction either).
        LinkFixtures.danglingDirectoryLink(ws.resolve("a"), ws.resolve("b"));
        LinkFixtures.danglingDirectoryLink(ws.resolve("b"), ws.resolve("a"));
        Path key = KernelPaths.physical(ws.resolve("a").resolve("f"));
        assertTrue(KernelPaths.climbs(key), key.toString());
        assertEquals(ws.resolve("a").resolve("f"), key.normalize(), "the key still names the path as written");
    }

    /** A junction whose folder was removed: the JDK reads no target of a junction, so the place is not known. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0643")
    void aJunctionWhoseFolderIsGoneIsNoKnownPlace() throws IOException {
        Path ws = Files.createDirectories(temp.resolve("ws"));
        Path gone = Files.createDirectories(temp.resolve("outside").resolve("gone"));
        LinkFixtures.junctionOrSkip(ws.resolve("j"), gone);
        Files.delete(gone);
        assertTrue(Files.exists(ws.resolve("j"), LinkOption.NOFOLLOW_LINKS) && !Files.exists(ws.resolve("j")), "the junction is there and its folder is not");
        Path key = KernelPaths.physical(ws.resolve("j").resolve("f"));
        assertTrue(KernelPaths.climbs(key), key.toString());
        assertFalse(KernelPaths.climbs(KernelPaths.physical(ws.resolve("new").resolve("f"))), "a missing file in a plain folder is a known place");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0013")
    void aRelativePathWithNoExistingNameIsPlacedUnderTheCurrentFolder() throws IOException {
        Path relative = Path.of("kernel-paths-missing-" + UUID.randomUUID(), "child");
        assumeTrue(Files.notExists(relative.getName(0), LinkOption.NOFOLLOW_LINKS), "the first name is not in the current folder");
        Path current = Path.of("").toAbsolutePath();
        Path key = KernelPaths.physical(relative);
        assertEquals(KernelPaths.physical(current.resolve(relative)), key);
        assertTrue(key.isAbsolute(), key.toString());
        assertEquals(current.toRealPath().resolve(relative), key);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0644")
    void aKeyClimbsWhenItHoldsAParentStep() {
        assertTrue(KernelPaths.climbs(Path.of("a", "..", "b")));
        assertFalse(KernelPaths.climbs(Path.of("a", "..b", "b..")));
        assertFalse(KernelPaths.climbs(Path.of("a", ".", "b")));
    }
}
