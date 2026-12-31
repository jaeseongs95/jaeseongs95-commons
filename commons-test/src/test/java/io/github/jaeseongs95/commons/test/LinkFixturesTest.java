// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import io.github.jaeseongs95.commons.test.LinkFixtures.Kind;

@VeridgerKind("SEC")
class LinkFixturesTest {
    @TempDir
    Path work;

    @Test
    void aDirectoryLinkShowsTheFolderItPointsAtWhateverKindWasMade() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Files.writeString(target.resolve("inside.txt"), "x");
        Path link = work.resolve("link");

        Kind kind = LinkFixtures.directoryLink(link, target);

        assertTrue(Files.isDirectory(link));
        assertEquals("x", Files.readString(link.resolve("inside.txt")));
        assertEquals(target.toRealPath(), link.toRealPath());
        assertTrue(LinkFixtures.isLink(link));
        assertEquals(kind == Kind.SYMBOLIC_LINK, Files.isSymbolicLink(link), "the kind that is reported is the kind that is there");
        assertFalse(LinkFixtures.isLink(target));
    }

    @Test
    void aSymbolicLinkMayPointAtAFileOrAtNothing() throws IOException {
        Path file = Files.writeString(work.resolve("file.txt"), "y");
        Path toFile = LinkFixtures.symbolicLink(work.resolve("to-file"), file);
        Path dangling = LinkFixtures.symbolicLink(work.resolve("dangling"), work.resolve("missing"));

        assertTrue(Files.isSymbolicLink(toFile));
        assertEquals("y", Files.readString(toFile));
        assertTrue(Files.isSymbolicLink(dangling));
        assertFalse(Files.exists(dangling));
        assertTrue(LinkFixtures.isLink(dangling));
    }

    @Test
    void aTargetThatIsNotAFolderIsAMistakeOfTheTestAndIsNamed() {
        Path missing = work.resolve("no-such-folder");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LinkFixtures.directoryLink(work.resolve("link"), missing)).getMessage().contains("no-such-folder"));
        assertThrows(IllegalArgumentException.class, () -> LinkFixtures.junction(work.resolve("link"), missing));
    }

    @Test
    void aMissingFolderForTheLinkIsAMistakeOfTheTestAndIsNotHiddenAsAnAssumption() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        assertThrows(java.nio.file.NoSuchFileException.class, () -> LinkFixtures.symbolicLink(work.resolve("no-folder").resolve("link"), target));
    }

    @Test
    void aDirectoryLinkToAFolderThatIsGoneIsStillALink() throws IOException {
        Path missing = work.resolve("gone");
        Path link = work.resolve("link");

        LinkFixtures.danglingDirectoryLink(link, missing);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.exists(link), "the link leads nowhere");
    }

    @Test
    void aJunctionIsALinkThatIsNotASymbolicLink() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Files.writeString(target.resolve("inside.txt"), "z");

        Path link = LinkFixtures.junction(work.resolve("junction"), target);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("z", Files.readString(link.resolve("inside.txt")));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0015")
    @ValueSource(strings = {"a&ver", "b&md,INJECTED", "%TEMP%", "!OS!", "c^d", "with spaces"})
    void aJunctionHandlesShellMetacharactersWithoutCommandInjection(String folderName) throws IOException {
        Path injected = Path.of("INJECTED");
        boolean existedBefore = Files.exists(injected);
        Path target = Files.createDirectory(work.resolve("target-" + folderName));
        Files.writeString(target.resolve("inside.txt"), "safe");
        Path link = work.resolve("link-" + folderName);

        LinkFixtures.junction(link, target);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("safe", Files.readString(link.resolve("inside.txt")));
        assertEquals(existedBefore, Files.exists(injected), "cmd metacharacters must not execute extra commands");
    }

    @Test
    void junctionPathValidationRejectsQuotesLineBreaksAndNul() {
        for (String bad : List.of("a\"b", "a\rb", "a\nb", "a\u0000b")) {
            Path fake = fakePath(bad);
            assertThrows(IllegalArgumentException.class, () -> LinkFixtures.requireSafeJunctionPath("link", fake));
        }
    }

    private static Path fakePath(String text) {
        Path[] holder = new Path[1];
        holder[0] = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class}, (_, method, _) -> switch (method.getName()) {
            case "toAbsolutePath" -> holder[0];
            case "toString" -> text;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return holder[0];
    }
}
