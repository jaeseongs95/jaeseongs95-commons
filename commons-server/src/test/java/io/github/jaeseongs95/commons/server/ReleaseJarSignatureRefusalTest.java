// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The ways a jar that was tampered with or signed by several keys is refused; the jars are made with the JDK's own signer. */
class ReleaseJarSignatureRefusalTest {
    @TempDir
    static Path folder;
    private static SignedReleaseJars release;
    private static SignedReleaseJars other;

    @BeforeAll
    static void keys() throws Exception {
        release = SignedReleaseJars.in(folder.resolve("release"));
        other = SignedReleaseJars.in(folder.resolve("other"));
    }

    private static JarSignatureException refused(Path jar) {
        return assertThrows(JarSignatureException.class, () -> ReleaseJarSignature.signer(jar));
    }

    @Test
    void anEntryWithTwoSignersIsRefused() throws Exception {
        Path twice = other.signedAs(release.signed("2.1.0"), "SECOND");

        JarSignatureException refusal = refused(twice);

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertTrue(refusal.getMessage().contains("more than one signer"), refusal.getMessage());
    }

    @Test
    void entriesSignedByDifferentCertificatesAreRefused() throws Exception {
        Path first = release.signed("2.1.0");
        Path second = other.signedAs(renamed(release.unsigned("2.1.0"), "b.txt"), "SECOND");
        Path merged = folder.resolve("merged.jar");
        try (JarFile one = new JarFile(first.toFile()); JarFile two = new JarFile(second.toFile())) {
            Manifest manifest = new Manifest(one.getManifest());
            manifest.getEntries().putAll(two.getManifest().getEntries());
            try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(merged), manifest)) {
                for (JarFile source : new JarFile[] {one, two}) {
                    for (JarEntry entry : source.stream().filter(entry -> !entry.getName().equals(JarFile.MANIFEST_NAME)).toList()) {
                        copy(source, entry, out);
                    }
                }
            }
        }

        JarSignatureException refusal = refused(merged);

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertTrue(refusal.getMessage().contains("another certificate"), refusal.getMessage());
    }

    @Test
    void anEntryChangedAfterSigningIsRefusedWithTheVerifiersReason() throws Exception {
        Path jar = release.signed("2.1.0");
        Path changed = folder.resolve("changed.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(changed))) {
            for (JarEntry entry : source.stream().toList()) {
                if (entry.getName().equals("a.txt")) {
                    SignedReleaseJars.entry(out, "a.txt", "tampered");
                } else {
                    copy(source, entry, out);
                }
            }
        }

        JarSignatureException refusal = refused(changed);

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertInstanceOf(SecurityException.class, refusal.getCause());
    }

    @Test
    void aFolderEntryNeedsNoSignature() throws Exception {
        Path jar = release.signed("2.1.0");
        Path withFolder = folder.resolve("folder.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(withFolder))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            out.putNextEntry(new JarEntry("empty/"));
            out.closeEntry();
        }

        assertDoesNotThrow(() -> ReleaseJarSignature.verify(withFolder, release.certificate(), "2.1.0"));
    }

    @Test
    void aSignedJarThatNamesNoVersionIsNotTheReleaseAskedFor() throws Exception {
        Path plain = folder.resolve("no-version.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(plain), manifest)) {
            SignedReleaseJars.entry(out, "a.txt", "content");
        }
        Path jar = release.signedAs(plain, "RELEASE");

        IOException refusal = assertThrows(IOException.class, () -> ReleaseJarSignature.verify(jar, release.certificate(), "2.1.0"));

        assertFalse(refusal instanceof JarSignatureException, "the signature is good; the release is the wrong one");
        assertTrue(refusal.getMessage().contains("2.1.0"), refusal.getMessage());
    }

    /** An unsigned jar with the manifest of {@code source} and one entry of the given name. */
    private static Path renamed(Path source, String name) throws IOException {
        Path jar = folder.resolve("renamed-" + name + ".jar");
        try (JarFile file = new JarFile(source.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), file.getManifest())) {
            out.putNextEntry(new JarEntry(name));
            out.write("second".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return jar;
    }

    private static void copy(JarFile source, JarEntry entry, JarOutputStream out) throws IOException {
        out.putNextEntry(new JarEntry(entry.getName()));
        try (InputStream in = source.getInputStream(entry)) {
            in.transferTo(out);
        }
        out.closeEntry();
    }
}
