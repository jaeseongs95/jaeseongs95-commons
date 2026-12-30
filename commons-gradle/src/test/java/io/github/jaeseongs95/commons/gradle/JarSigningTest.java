// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Locale;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * The signing of a jar with the JDK's own programs: a key made here by {@code keytool}, the jar signed by {@link SignJarTask} and judged by the task that verifies.
 * Nothing of a real release key is used.
 */
@VeridgerKind("SEC")
class JarSigningTest {
    private static final String PASSWORD = "throwaway-test-password";

    @TempDir
    Path folder;

    private Project project;
    private Path unsigned;
    private Path signed;

    @BeforeEach
    void keyAndJar() throws IOException, InterruptedException {
        project = ProjectBuilder.builder().withProjectDir(Files.createDirectory(folder.resolve("project")).toFile()).build();
        newKey("release");
        unsigned = folder.resolve("product-6.0.0.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, "6.0.0");
        try (OutputStream file = Files.newOutputStream(unsigned); JarOutputStream jar = new JarOutputStream(file, manifest)) {
            jar.putNextEntry(new JarEntry("a/Main.class"));
            jar.write(new byte[] {1, 2, 3});
            jar.closeEntry();
        }
        signed = folder.resolve("signed").resolve("product-6.0.0.jar");
    }

    private SignJarTask signTask(String name, String keystore) {
        SignJarTask task = project.getTasks().register(name, SignJarTask.class).get();
        task.getUnsignedJar().set(unsigned.toFile());
        task.getOutputDirectory().set(signed.getParent().toFile());
        // Set on the task, so that no property or variable of the computer that runs this test is used.
        task.getKeystore().set(keystore);
        task.getAlias().set("release");
        task.getStorePassword().set(PASSWORD);
        task.getKeyPassword().set(PASSWORD);
        task.getStoreType().set("PKCS12");
        task.getTimestampAuthority().set("");
        return task;
    }

    private VerifySignedJarTask verifyTask() {
        VerifySignedJarTask task = project.getTasks().register("verify", VerifySignedJarTask.class).get();
        task.getSignedJar().set(signed.toFile());
        task.getUnsignedJar().set(unsigned.toFile());
        task.getExpectedCertificateSha256().set("");
        return task;
    }

    private void newKey(String alias) throws IOException, InterruptedException {
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keystore", folder.resolve("test.p12").toString(),
                "-storetype", "PKCS12", "-storepass", PASSWORD, "-alias", alias, "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=" + alias, "-validity", "2")
                .redirectErrorStream(true).redirectOutput(folder.resolve("keytool.log").toFile()).start();
        assertEquals(0, keytool.waitFor(), Files.readString(folder.resolve("keytool.log")));
    }

    private void sign() {
        signTask("sign", folder.resolve("test.p12").toString()).sign();
    }

    @Test
    void aSignedJarVerifiesWithItsChecksumAndTheUnsignedJarStaysAsItWas() throws IOException {
        byte[] before = Files.readAllBytes(unsigned);

        sign();
        verifyTask().verify();

        assertEquals(SignedJars.sha256(signed) + "  product-6.0.0.jar\n", Files.readString(signed.resolveSibling("product-6.0.0.jar.sha256"), StandardCharsets.UTF_8));
        assertArrayEquals(before, Files.readAllBytes(unsigned));
        assertFalse(SignedJars.signature(signed).timestamped());
    }

    @Test
    void signingWithoutTheSettingsSaysWhichAreMissingAndMakesNoJar() {
        SignJarTask task = signTask("unset", "");
        task.getStorePassword().set("");

        GradleException refused = assertThrows(GradleException.class, task::sign);

        assertTrue(refused.getMessage().contains("commons.sign.keystore (COMMONS_SIGN_KEYSTORE)"), refused.getMessage());
        assertTrue(refused.getMessage().contains("commons.sign.storepass (COMMONS_SIGN_STOREPASS)"), refused.getMessage());
        assertFalse(refused.getMessage().contains("commons.sign.alias"), refused.getMessage());
        assertFalse(Files.exists(signed));
    }

    @Test
    void anUnsignedJarIsRefusedThoughJarsignerAcceptsIt() throws IOException {
        Files.createDirectories(signed.getParent());
        Files.copy(unsigned, signed);

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("is not signed"), refused.getMessage());
    }

    @Test
    void anEntryAddedAfterSigningIsRefused() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(signed)) {
            Files.writeString(zip.getPath("added.txt"), "added after the signature");
        }

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("added.txt"), refused.getMessage());
    }

    @Test
    void aSignedJarOfOtherContentThanTheUnsignedOneIsRefused() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(unsigned)) {
            Files.writeString(zip.getPath("newer.txt"), "built from other sources");
        }

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("does not hold the entries"), refused.getMessage());
    }

    @Test
    void anotherCertificateThanTheExpectedOneIsRefused() {
        sign();
        VerifySignedJarTask task = verifyTask();
        task.getExpectedCertificateSha256().set("00".repeat(32));

        GradleException refused = assertThrows(GradleException.class, task::verify);

        assertTrue(refused.getMessage().contains("another certificate"), refused.getMessage());
    }

    @Test
    void theExpectedFingerprintIsReadAsKeytoolPrintsIt() {
        sign();
        String printed = SignedJars.signature(signed).certificateSha256().toUpperCase(Locale.ROOT).replaceAll("(..)(?!$)", "$1:");
        VerifySignedJarTask task = verifyTask();
        task.getExpectedCertificateSha256().set(printed);

        assertDoesNotThrow(task::verify);
    }

    @Test
    void anEntryChangedAfterSigningDoesNotMatchTheSignature() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(signed)) {
            Files.write(zip.getPath("a", "Main.class"), new byte[] {3, 2, 1});
        }

        GradleException refused = assertThrows(GradleException.class, () -> SignedJars.signature(signed));

        assertTrue(refused.getMessage().contains("does not match its signature"), refused.getMessage());
    }

    @Test
    void aJarSignedBySecondSignerIsRefused() throws IOException, InterruptedException {
        sign();
        newKey("second");
        SignJarTask again = signTask("again", folder.resolve("test.p12").toString());
        again.getUnsignedJar().set(signed.toFile());
        again.getOutputDirectory().set(folder.resolve("twice").toFile());
        again.getAlias().set("second");
        again.sign();

        GradleException refused = assertThrows(GradleException.class, () -> SignedJars.signature(folder.resolve("twice").resolve("product-6.0.0.jar")));

        assertTrue(refused.getMessage().contains("more than one signer"), refused.getMessage());
    }

    private static void renamePlaceholderEntryToMainClass(Path file) throws IOException {
        byte[] raw = Files.readAllBytes(file);
        byte[] needle = "a/Xain.class".getBytes(StandardCharsets.US_ASCII);
        byte[] replacement = "a/Main.class".getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i <= raw.length - needle.length; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (raw[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                System.arraycopy(replacement, 0, raw, i, replacement.length);
            }
        }
        Files.write(file, raw);
    }

    @Test
    void duplicateZipEntryIsRefused() throws IOException {
        Path duplicate = folder.resolve("duplicate.jar");
        try (OutputStream out = Files.newOutputStream(duplicate); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("a/Main.class"));
            zip.write(new byte[] {1, 2, 3});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("a/Xain.class"));
            zip.write(new byte[] {4, 5, 6});
            zip.closeEntry();
        }
        renamePlaceholderEntryToMainClass(duplicate);

        GradleException refusedSig = assertThrows(GradleException.class, () -> SignedJars.signature(duplicate));
        assertTrue(refusedSig.getMessage().contains("duplicate entry"), refusedSig.getMessage());
        GradleException refusedSame = assertThrows(GradleException.class, () -> SignedJars.verifySameContent(unsigned, duplicate));
        assertTrue(refusedSame.getMessage().contains("duplicate entry"), refusedSame.getMessage());

        sign();
        Path signedDuplicate = folder.resolve("signed-duplicate.jar");
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(signed));
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(signedDuplicate))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                in.transferTo(out);
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry("a/Xain.class"));
            out.write(new byte[] {4, 5, 6});
            out.closeEntry();
        }
        renamePlaceholderEntryToMainClass(signedDuplicate);

        GradleException refusedSignedSig = assertThrows(GradleException.class, () -> SignedJars.signature(signedDuplicate));
        assertTrue(refusedSignedSig.getMessage().contains("duplicate entry"), refusedSignedSig.getMessage());
        GradleException refusedSignedSame = assertThrows(GradleException.class, () -> SignedJars.verifySameContent(unsigned, signedDuplicate));
        assertTrue(refusedSignedSame.getMessage().contains("duplicate entry"), refusedSignedSame.getMessage());
    }

    @Test
    void unsignedMetaInfSigAndForgedSignatureEntriesAreRefused() throws IOException {
        sign();
        String[] injectedEntries = {
                "SIG-EVIL.class",
                "SIG-payload",
                "SIG-payload.jar",
                "SIG-payload.txt",
                "SIG-FOO.BAR.TXT",
                "EVIL.RSA",
                "EVIL.SF"
        };
        for (int index = 0; index < injectedEntries.length; index++) {
            String injected = injectedEntries[index];
            Path tampered = folder.resolve("tampered-" + index + ".jar");
            Files.copy(signed, tampered);
            try (FileSystem zip = FileSystems.newFileSystem(tampered)) {
                Files.write(zip.getPath("META-INF", injected), new byte[] {9, 9, 9});
            }
            assertThrows(GradleException.class, () -> SignedJars.signature(tampered), "signature() must reject META-INF/" + injected);
            assertThrows(GradleException.class, () -> SignedJars.verifySameContent(unsigned, tampered), "verifySameContent() must reject META-INF/" + injected);
        }

        Path forgedPair = folder.resolve("forged-pair.jar");
        Files.copy(signed, forgedPair);
        try (FileSystem zip = FileSystems.newFileSystem(forgedPair)) {
            Files.write(zip.getPath("META-INF", "EVIL.SF"), new byte[] {1, 2});
            Files.write(zip.getPath("META-INF", "EVIL.RSA"), new byte[] {3, 4});
        }
        assertThrows(GradleException.class, () -> SignedJars.signature(forgedPair), "forged signature pair must be rejected");
        assertThrows(GradleException.class, () -> SignedJars.verifySameContent(unsigned, forgedPair), "forged signature pair must be rejected");
    }

    @Test
    void nonEmptyDirectoryEntryIsRefused() throws IOException {
        Path badDir = folder.resolve("non-empty-dir.jar");
        try (OutputStream out = Files.newOutputStream(badDir); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("dir/"));
            zip.write(new byte[] {1, 2, 3});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("a/Main.class"));
            zip.write(new byte[] {1, 2, 3});
            zip.closeEntry();
        }

        GradleException refusedSig = assertThrows(GradleException.class, () -> SignedJars.signature(badDir));
        assertTrue(refusedSig.getMessage().contains("non-empty directory"), refusedSig.getMessage());
        GradleException refusedSame = assertThrows(GradleException.class, () -> SignedJars.requireSameContent(unsigned, badDir));
        assertTrue(refusedSame.getMessage().contains("non-empty directory"), refusedSame.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0018")
    void signJarTaskRejectsLeadingDashControlFormatBypassAndSignedJarsRejectsForgedMetadata() throws IOException, InterruptedException {
        SignJarTask badKeystore = signTask("badKeystore", "-evil");
        assertThrows(GradleException.class, badKeystore::sign);

        String middleDot = Character.toString(0x00B7);
        String[] bypasses = {
                "-evil", "\u0001-conf", "\u0001-debug", "\u0001-verify", "\u200B-conf", "\uFEFF-verify", " -conf",
                "conf", " conf", "debug", "verify", "VERIFY", "de-bug", "c o n f", "storepass:env",
                "\u0300-conf", "\u00A0-conf", "\u2000-debug", "conf\u0301", middleDot + "conf", middleDot + "debug"
        };
        for (int index = 0; index < bypasses.length; index++) {
            String bypass = bypasses[index];
            SignJarTask badAlias = signTask("badAlias_" + index, folder.resolve("test.p12").toString());
            badAlias.getAlias().set(bypass);
            assertThrows(GradleException.class, badAlias::sign, "alias must reject: " + bypass);

            SignJarTask badStoreType = signTask("badStoreType_" + index, folder.resolve("test.p12").toString());
            badStoreType.getStoreType().set(bypass);
            assertThrows(GradleException.class, badStoreType::sign, "storeType must reject: " + bypass);
        }
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeOptionValue("alias", middleDot + "conf"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeOptionValue("alias", middleDot + "debug"));

        SignJarTask badTsaDash = signTask("badTsaDash", folder.resolve("test.p12").toString());
        badTsaDash.getTimestampAuthority().set("-evil");
        assertThrows(GradleException.class, badTsaDash::sign);

        SignJarTask badTsaScheme = signTask("badTsaScheme", folder.resolve("test.p12").toString());
        badTsaScheme.getTimestampAuthority().set("file:///tmp/tsa");
        assertThrows(GradleException.class, badTsaScheme::sign);

        // File paths accept decomposed Unicode combining marks (e.g., macOS NFD paths) while rejecting control, format, leading dash, non-ASCII spaces, and colliding option names.
        String nfdHangul = Normalizer.normalize("한글", Normalizer.Form.NFD);
        assertDoesNotThrow(() -> SignJarTask.requireSafeFilePath("keystore path", "/Users/user/Cafe\u0301/app.jar"));
        assertDoesNotThrow(() -> SignJarTask.requireSafeFilePath("keystore path", "/Users/my user/Cafe\u0301/app.jar"));
        assertDoesNotThrow(() -> SignJarTask.requireSafeFilePath("keystore path", "/Users/user/" + nfdHangul + "/app.jar"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "-evil"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "\u0001-conf"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "\u200B-conf"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "\u00A0-conf"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "conf"));
        assertThrows(GradleException.class, () -> SignJarTask.requireSafeFilePath("keystore path", "conf\u0301"));

        if (nativeCharset().newEncoder().canEncode("Cafe\u0301")) {
            Path nfdDir = Files.createDirectories(folder.resolve("Cafe\u0301"));
            Path nfdKeystore = Files.copy(folder.resolve("test.p12"), nfdDir.resolve("test.p12"));
            Path nfdUnsigned = Files.copy(unsigned, nfdDir.resolve("nfd-product.jar"));
            Path nfdOutDir = Files.createDirectories(nfdDir.resolve("out"));
            SignJarTask nfdSign = signTask("signNfd", nfdKeystore.toString());
            nfdSign.getUnsignedJar().set(nfdUnsigned.toFile());
            nfdSign.getOutputDirectory().set(nfdOutDir.toFile());
            nfdSign.sign();
            Path nfdSigned = nfdOutDir.resolve("nfd-product.jar");
            VerifySignedJarTask nfdVerify = project.getTasks().register("verifyNfd", VerifySignedJarTask.class).get();
            nfdVerify.getSignedJar().set(nfdSigned.toFile());
            nfdVerify.getUnsignedJar().set(nfdUnsigned.toFile());
            nfdVerify.getExpectedCertificateSha256().set("");
            assertDoesNotThrow(nfdVerify::verify);
        }

        // Child jarsigner JVM is pinned to en_US, so aliases that collide with options in other locales (such as "veryfy" in lt_LT) sign and verify cleanly.
        newKey("veryfy");
        Path veryfyOutDir = Files.createDirectories(folder.resolve("veryfy-out"));
        SignJarTask veryfySign = signTask("signVeryfy", folder.resolve("test.p12").toString());
        veryfySign.getAlias().set("veryfy");
        veryfySign.getOutputDirectory().set(veryfyOutDir.toFile());
        veryfySign.sign();
        Path veryfySigned = veryfyOutDir.resolve(unsigned.getFileName());
        assertFalse(SignedJars.signature(veryfySigned).certificateSha256().isBlank());
        VerifySignedJarTask veryfyVerify = project.getTasks().register("verifyVeryfy", VerifySignedJarTask.class).get();
        veryfyVerify.getSignedJar().set(veryfySigned.toFile());
        veryfyVerify.getUnsignedJar().set(unsigned.toFile());
        veryfyVerify.getExpectedCertificateSha256().set("");
        assertDoesNotThrow(veryfyVerify::verify);

        unsignedMetaInfSigAndForgedSignatureEntriesAreRefused();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0020")
    void signJarTaskRefusesToOverwriteUnsignedJarDirectlyOrThroughDirectoryLink() throws IOException {
        Path inputDir = Files.createDirectory(folder.resolve("unsigned-input"));
        Path inputJar = Files.copy(unsigned, inputDir.resolve("product-6.0.0.jar"));
        byte[] originalBytes = Files.readAllBytes(inputJar);

        SignJarTask sameDirTask = signTask("signSameDir", folder.resolve("test.p12").toString());
        sameDirTask.getUnsignedJar().set(inputJar.toFile());
        sameDirTask.getOutputDirectory().set(inputJar.getParent().toFile());
        GradleException directRefused = assertThrows(GradleException.class, sameDirTask::sign);
        assertTrue(directRefused.getMessage().contains("must not overwrite the unsigned jar"), directRefused.getMessage());
        assertTrue(Files.exists(inputJar), "unsigned jar must remain intact when outputDirectory matches input parent");
        assertArrayEquals(originalBytes, Files.readAllBytes(inputJar));

        Path linkedOutput = folder.resolve("linked-output");
        LinkFixtures.directoryLink(linkedOutput, inputJar.getParent());
        try {
            SignJarTask linkedDirTask = signTask("signLinkedDir", folder.resolve("test.p12").toString());
            linkedDirTask.getUnsignedJar().set(inputJar.toFile());
            linkedDirTask.getOutputDirectory().set(linkedOutput.toFile());
            GradleException linkedRefused = assertThrows(GradleException.class, linkedDirTask::sign);
            assertTrue(linkedRefused.getMessage().contains("must not overwrite the unsigned jar"), linkedRefused.getMessage());
            assertTrue(Files.exists(inputJar), "unsigned jar must remain intact when outputDirectory links to input parent");
            assertArrayEquals(originalBytes, Files.readAllBytes(inputJar));
        } finally {
            Files.deleteIfExists(linkedOutput);
        }
    }

    private static Charset nativeCharset() {
        String name = System.getProperty("native.encoding");
        if (name != null && Charset.isSupported(name)) {
            return Charset.forName(name);
        }
        return Charset.defaultCharset();
    }
}
