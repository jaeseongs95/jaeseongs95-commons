// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("SEC")
class FileSystemPhysicalPathResolverTest {
    @TempDir
    Path work;

    private final PhysicalPathResolver resolver = new FileSystemPhysicalPathResolver(new CaseSensitivity(".case-probe-test-"));

    /** Whether the disk of the test folder keeps names that differ by case apart, found by making a file and asking for it in the other case. */
    private boolean foldsCase() throws IOException {
        Files.createFile(work.resolve("Fold-Probe.tmp"));
        try {
            return Files.exists(work.resolve("fold-probe.tmp"));
        } finally {
            Files.delete(work.resolve("Fold-Probe.tmp"));
        }
    }

    private String expectedKey(Path physical) throws IOException {
        String key = physical.toString().replace(physical.getFileSystem().getSeparator(), "/");
        return foldsCase() ? key.toLowerCase(Locale.ROOT) : key;
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0146")
    void aPathThatIsNotAbsoluteIsRefused() {
        assertThrows(PhysicalPathResolutionException.class, () -> resolver.resolveCanonicalKey(Path.of("relative", "x")));
        assertThrows(PhysicalPathResolutionException.class, () -> resolver.resolveCanonicalKey(null));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0147")
    void theKeyIsTheRealPathWrittenWithSlashesAndFoldedWhenTheFileSystemFoldsCase() throws IOException {
        Path folder = Files.createDirectories(work.resolve("Src").resolve("Main"));
        Path file = Files.createFile(folder.resolve("App.java"));
        String key = resolver.resolveCanonicalKey(file.toAbsolutePath().normalize());
        assertEquals(expectedKey(file.toRealPath()), key);
        assertFalse(key.contains("\\"), key);
    }

    /** The nearest folder that exists is a link: the file that will be made lies where it leads. */
    @Test
    @VeridgerCase("CF-TC-SEC-0148")
    void aPathThatDoesNotExistYetIsKeyedThroughItsNearestExistingFolder() throws IOException {
        Path folder = Files.createDirectories(work.resolve("Src"));
        Path alias = work.resolve("alias");
        LinkFixtures.directoryLink(alias, folder);
        String key = resolver.resolveCanonicalKey(alias.toAbsolutePath().resolve("New").resolve("Deep.txt"));
        assertEquals(expectedKey(folder.toRealPath().resolve("New").resolve("Deep.txt")), key);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0149")
    void aLinkAndItsTargetHaveTheSameKey() throws IOException {
        Path real = Files.createDirectories(work.resolve("real"));
        Path alias = work.resolve("alias");
        LinkFixtures.directoryLink(alias, real);
        assertEquals(resolver.resolveCanonicalKey(real.toAbsolutePath().normalize().resolve("f.txt")), resolver.resolveCanonicalKey(alias.toAbsolutePath().normalize().resolve("f.txt")));
    }

    /** What is written through a link whose target is missing lands at the target: the key is the target's, as a write through it lands. */
    @Test
    @VeridgerCase("CF-TC-SEC-0150")
    void aDanglingLinkIsFollowedToWhereItLeads() throws IOException {
        Path dangling = LinkFixtures.symbolicLink(work.resolve("dangling"), work.resolve("nowhere"));
        assertEquals(expectedKey(work.toRealPath().resolve("nowhere").resolve("x.txt")), resolver.resolveCanonicalKey(dangling.toAbsolutePath().resolve("x.txt")));
    }

    /** A {@code ..} after a link climbs from where the link leads, on every operating system: the text {@code alias/..} is not erased before the link is followed. */
    @Test
    @VeridgerCase("CF-TC-SEC-0151")
    void aStepUpAfterALinkClimbsFromWhereTheLinkLeads() throws IOException {
        Path deep = Files.createDirectories(work.resolve("elsewhere").resolve("deep"));
        Path alias = work.resolve("alias");
        LinkFixtures.directoryLink(alias, deep);
        Path written = alias.toAbsolutePath().resolve("..").resolve("x.txt");
        assertEquals(expectedKey(work.toRealPath().resolve("elsewhere").resolve("x.txt")), resolver.resolveCanonicalKey(written));
    }

    /**
     * Where the file system takes two cases for one, a name and its other case are one key, and the Kelvin sign (U+212A) and the letter k are two: NTFS keeps them apart, and a
     * lower-case fold would join them.
     */
    @Test
    @VeridgerCase("CF-TC-SEC-0152")
    void theCaseFoldJoinsTheCasesOfALetterAndKeepsTheKelvinSignApartFromK() throws IOException {
        Assumptions.assumeTrue(foldsCase(), "the test folder's file system keeps cases apart");
        assertEquals(resolver.resolveCanonicalKey(work.toAbsolutePath().resolve("K.txt")), resolver.resolveCanonicalKey(work.toAbsolutePath().resolve("k.txt")));
        String kelvinSign = Character.toString(0x212A) + ".txt"; // looks like the letter K
        assertNotEquals(resolver.resolveCanonicalKey(work.toAbsolutePath().resolve(kelvinSign)), resolver.resolveCanonicalKey(work.toAbsolutePath().resolve("k.txt")));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0153")
    void aRootIsKeyedWithOneSlashAndNoBackslash() throws IOException {
        Path root = work.toAbsolutePath().getRoot();
        assertEquals(expectedKey(root), resolver.resolveCanonicalKey(root));
    }
}
