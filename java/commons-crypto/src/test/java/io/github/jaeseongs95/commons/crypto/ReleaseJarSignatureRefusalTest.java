// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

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
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The ways a jar that was tampered with or signed by several keys is refused; the jars are made with the JDK's own signer. */
@VeridgerKind("SEC")
class ReleaseJarSignatureRefusalTest {
    @TempDir
    static Path folder;
    private static @Nullable SignedReleaseJars release;
    private static @Nullable SignedReleaseJars other;

    @BeforeAll
    static void keys() throws Exception {
        release = SignedReleaseJars.in(folder.resolve("release"));
        other = SignedReleaseJars.in(folder.resolve("other"));
    }

    private static JarSignatureException refused(Path jar) {
        return assertThrows(JarSignatureException.class, () -> ReleaseJarSignature.signer(jar));
    }

    /** A signer that {@link #keys} made. */
    private static SignedReleaseJars release() {
        return Objects.requireNonNull(release, "release");
    }

    /** A signer that {@link #keys} made. */
    private static SignedReleaseJars other() {
        return Objects.requireNonNull(other, "other");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0218")
    void anEntryWithTwoSignersIsRefused() throws Exception {
        Path twice = other().signedAs(release().signed("2.1.0"), "SECOND");

        JarSignatureException refusal = refused(twice);

        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertTrue(refusal.getMessage().contains("more than one signer"), refusal.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0219")
    void entriesSignedByDifferentCertificatesAreRefused(@TempDir Path work) throws Exception {
        Path first = release().signed("2.1.0");
        Path second = other().signedAs(renamed(release().unsigned("2.1.0"), work), "SECOND");
        Path merged = work.resolve("merged.jar");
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
    @VeridgerCase("CF-TC-SEC-0220")
    void anEntryChangedAfterSigningIsRefusedWithTheVerifiersReason(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path changed = work.resolve("changed.jar");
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
    @VeridgerCase("CF-TC-SEC-0221")
    void aFolderEntryNeedsNoSignature(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path withFolder = work.resolve("folder.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(withFolder))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            out.putNextEntry(new JarEntry("empty/"));
            out.closeEntry();
        }

        assertDoesNotThrow(() -> ReleaseJarSignature.verify(withFolder, release().certificate(), "2.1.0"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0222")
    void aSignedJarThatNamesNoVersionIsNotTheReleaseAskedFor(@TempDir Path work) throws Exception {
        Path plain = work.resolve("no-version.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(plain), manifest)) {
            SignedReleaseJars.entry(out, "a.txt", "content");
        }
        Path jar = release().signedAs(plain, "RELEASE");

        IOException refusal = assertThrows(IOException.class, () -> ReleaseJarSignature.verify(jar, release().certificate(), "2.1.0"));

        assertFalse(refusal instanceof JarSignatureException, "the signature is good; the release is the wrong one");
        assertTrue(refusal.getMessage().contains("2.1.0"), refusal.getMessage());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0013")
    @ValueSource(strings = {
            "META-INF/SIG-payload",
            "META-INF/SIG-payload.jar",
            "META-INF/SIG-payload.txt",
            "META-INF/SIG-FOO.BAR.TXT",
            "META-INF/SIG-payload.class",
            "META-INF/SIG-config.properties",
            "META-INF/SIG-empty.",
            "META-INF/SIG-bad.a!",
            "META-INF/sub/SIG-abc",
            "META-INF/EVIL.RSA",
            "META-INF/EVIL.SF",
            "META-INF/RELEASE.DSA",
            "META-INF/manifest.mf"
    })
    void unsignedMetaInfSigAndForgedSignatureMetadataEntriesAreRefused(String injectedEntry, @TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path modified = work.resolve("injected-" + injectedEntry.replace('/', '_').replace('!', '_') + ".jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(modified))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            SignedReleaseJars.entry(out, injectedEntry, "unsigned-payload");
        }

        JarSignatureException refusal = assertThrows(JarSignatureException.class,
                () -> ReleaseJarSignature.verify(modified, release().certificate(), "2.1.0"));
        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0223")
    void forgedSignaturePairAlongsideRealSignatureIsRefused(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path modified = work.resolve("injected-evil-pair.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(modified))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            SignedReleaseJars.entry(out, "META-INF/EVIL.SF", "forged-sf");
            SignedReleaseJars.entry(out, "META-INF/EVIL.RSA", "forged-rsa");
        }

        JarSignatureException refusal = assertThrows(JarSignatureException.class,
                () -> ReleaseJarSignature.verify(modified, release().certificate(), "2.1.0"));
        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0224")
    void aDirectoryEntryContainingDataIsRefused(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path withNonEmptyDir = work.resolve("non-empty-dir.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(withNonEmptyDir))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            out.putNextEntry(new JarEntry("sneaky/"));
            out.write("payload".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        JarSignatureException refusal = assertThrows(JarSignatureException.class,
                () -> ReleaseJarSignature.verify(withNonEmptyDir, release().certificate(), "2.1.0"));
        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertTrue(refusal.getMessage().contains("contains data"), refusal.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0225")
    void duplicateZipEntryNamesAreRefused(@TempDir Path work) throws Exception {
        Path jar = release().signed("2.1.0");
        Path withTwoDirs = work.resolve("two-dirs.jar");
        try (JarFile source = new JarFile(jar.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(withTwoDirs))) {
            for (JarEntry entry : source.stream().toList()) {
                copy(source, entry, out);
            }
            out.putNextEntry(new JarEntry("dir1/"));
            out.closeEntry();
            out.putNextEntry(new JarEntry("dir2/"));
            out.closeEntry();
        }

        byte[] raw = Files.readAllBytes(withTwoDirs);
        byte[] target = "dir2/".getBytes(StandardCharsets.UTF_8);
        byte[] replacement = "dir1/".getBytes(StandardCharsets.UTF_8);
        int replaced = 0;
        for (int i = 0; i <= raw.length - target.length; i++) {
            boolean match = true;
            for (int j = 0; j < target.length; j++) {
                if (raw[i + j] != target[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                System.arraycopy(replacement, 0, raw, i, replacement.length);
                replaced++;
            }
        }
        assertEquals(2, replaced, "expected local header and central directory occurrences");
        Path duplicated = work.resolve("duplicate-entry.jar");
        Files.write(duplicated, raw);

        JarSignatureException refusal = assertThrows(JarSignatureException.class,
                () -> ReleaseJarSignature.verify(duplicated, release().certificate(), "2.1.0"));
        assertEquals(JarSignatureException.Refusal.NOT_SIGNED, refusal.refusal());
        assertTrue(refusal.getMessage().contains("duplicate entry"), refusal.getMessage());
    }

    /** An unsigned jar with the manifest of {@code source} and one entry named {@code b.txt}. */
    private static Path renamed(Path source, Path work) throws IOException {
        Path jar = work.resolve("renamed-b.txt.jar");
        try (JarFile file = new JarFile(source.toFile()); JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), file.getManifest())) {
            out.putNextEntry(new JarEntry("b.txt"));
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
