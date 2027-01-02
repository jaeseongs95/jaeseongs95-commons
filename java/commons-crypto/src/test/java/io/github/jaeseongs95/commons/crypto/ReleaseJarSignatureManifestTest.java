// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The version a release names is taken only from a manifest the signature covers. */
@VeridgerKind("SEC")
class ReleaseJarSignatureManifestTest {
    @TempDir
    Path folder;

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0004")
    void aVersionChangedInTheManifestAfterSigningIsRefused() throws Exception {
        SignedReleaseJars release = SignedReleaseJars.in(folder);
        Path jar = release.signed("2.1.0");
        assertDoesNotThrow(() -> ReleaseJarSignature.verify(jar, release.certificate(), "2.1.0"));

        Path renamed = folder.resolve("renamed-version.jar");
        try (JarFile source = new JarFile(jar.toFile())) {
            Manifest manifest = new Manifest(source.getManifest());
            manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, "2.2.0");
            try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(renamed), manifest)) {
                for (JarEntry entry : source.stream().filter(entry -> !entry.getName().equals(JarFile.MANIFEST_NAME)).toList()) {
                    out.putNextEntry(new JarEntry(entry.getName()));
                    try (InputStream in = source.getInputStream(entry)) {
                        in.transferTo(out);
                    }
                    out.closeEntry();
                }
            }
        }

        JarSignatureException refusal = assertThrows(JarSignatureException.class, () -> ReleaseJarSignature.verify(renamed, release.certificate(), "2.2.0"));

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0217")
    void verifyOpensTheJarOncePreventingManifestSwapToctou() throws Exception {
        SignedReleaseJars release = SignedReleaseJars.in(folder.resolve("toctou"));
        Path valid = release.signed("2.1.0");
        Path otherVersion = release.signed("2.2.0");
        AtomicInteger opens = new AtomicInteger();

        ReleaseJarSignature.JarOpener swappingOpener = (path, verify) -> {
            int attempt = opens.incrementAndGet();
            return new JarFile((attempt == 1 ? path : otherVersion).toFile(), verify);
        };

        assertDoesNotThrow(() -> ReleaseJarSignature.verify(valid, release.certificate(), "2.1.0", swappingOpener));
        assertEquals(1, opens.get(), "verify must open the jar exactly once");

        assertThrows(NullPointerException.class, () -> ReleaseJarSignature.signer(nullValue()));
        assertThrows(NullPointerException.class, () -> ReleaseJarSignature.verify(nullValue(), release.certificate(), "2.1.0"));
        assertThrows(NullPointerException.class, () -> ReleaseJarSignature.verify(valid, nullValue(), "2.1.0"));
        assertThrows(NullPointerException.class, () -> ReleaseJarSignature.verify(valid, release.certificate(), nullValue()));
    }
}
