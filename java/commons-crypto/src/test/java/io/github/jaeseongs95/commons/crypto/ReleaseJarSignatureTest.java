// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipFile;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Only a jar whose every entry the running release's certificate signed, of the version asked for, passes. */
@VeridgerKind("SEC")
class ReleaseJarSignatureTest {
    @TempDir
    static Path folder;
    private static @Nullable SignedReleaseJars release;

    @BeforeAll
    static void aKey() throws Exception {
        release = SignedReleaseJars.in(folder);
    }

    private static JarSignatureException.Refusal refusal(Path jar, byte[] certificate) {
        return assertThrows(JarSignatureException.class, () -> ReleaseJarSignature.verify(jar, certificate, "2.1.0")).refusal();
    }

    /** The signer made before the tests. */
    private static SignedReleaseJars release() {
        return Objects.requireNonNull(release, "release");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0226")
    void theSignedReleaseOfTheVersionPasses() throws Exception {
        Path jar = release().signed("2.1.0");

        assertArrayEquals(release().certificate(), ReleaseJarSignature.signer(jar).orElseThrow());
        assertDoesNotThrow(() -> ReleaseJarSignature.verify(jar, release().certificate(), "2.1.0"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0227")
    void whatIsNotThatReleaseIsRefused(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path plain = release().unsigned("2.1.0");

        assertTrue(ReleaseJarSignature.signer(plain).isEmpty());
        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal(plain, release().certificate()));
        assertEquals(JarSignatureException.Refusal.OTHER_SIGNER, refusal(jar, SignedReleaseJars.in(work.resolve("other")).certificate()));
        assertThrows(IOException.class, () -> ReleaseJarSignature.verify(jar, release().certificate(), "2.2.0"), "an older release under a newer name");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0069")
    void anEntryRemovedAfterSigningIsRefused(@TempDir Path work) throws Exception {
        Path plain = work.resolve("two-entries.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, "2.1.0");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(plain), manifest)) {
            SignedReleaseJars.entry(out, "a.txt", "content");
            SignedReleaseJars.entry(out, "b.txt", "more content");
        }
        Path jar = release().signedAs(plain, "RELEASE");
        assertDoesNotThrow(() -> ReleaseJarSignature.verify(jar, release().certificate(), "2.1.0"));
        Path removed = work.resolve("removed.jar");
        try (ZipFile source = new ZipFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(removed))) {
            for (var entry : source.stream().filter(entry -> !"b.txt".equals(entry.getName())).toList()) {
                out.putNextEntry(new JarEntry(entry.getName()));
                source.getInputStream(entry).transferTo(out);
                out.closeEntry();
            }
        }

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal(removed, release().certificate()));
        JarSignatureException signer = assertThrows(JarSignatureException.class, () -> ReleaseJarSignature.signer(removed));
        assertTrue(signer.getMessage().contains("b.txt"), signer.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0228")
    void anEntryAddedAfterSigningIsRefused(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path added = work.resolve("added.jar");
        try (ZipFile source = new ZipFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(added))) {
            for (var entry : source.stream().toList()) {
                out.putNextEntry(new JarEntry(entry.getName()));
                source.getInputStream(entry).transferTo(out);
                out.closeEntry();
            }
            SignedReleaseJars.entry(out, "b.txt", "not signed");
        }

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal(added, release().certificate()));
    }
}
