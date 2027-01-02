// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;
import org.gradle.process.ExecSpec;
import org.gradle.process.JavaExecSpec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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
    @VeridgerCase("CF-TC-SEC-0291")
    void aSignedJarVerifiesWithItsChecksumAndTheUnsignedJarStaysAsItWas() throws IOException {
        byte[] before = Files.readAllBytes(unsigned);

        sign();
        verifyTask().verify();

        assertEquals(SignedJars.sha256(signed) + "  product-6.0.0.jar\n", Files.readString(signed.resolveSibling("product-6.0.0.jar.sha256"), StandardCharsets.UTF_8));
        assertArrayEquals(before, Files.readAllBytes(unsigned));
        assertFalse(SignedJars.signature(signed).timestamped());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0292")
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
    @VeridgerCase("CF-TC-SEC-0293")
    void anUnsignedJarIsRefusedThoughJarsignerAcceptsIt() throws IOException {
        Files.createDirectories(signed.getParent());
        Files.copy(unsigned, signed);

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("is not signed"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0294")
    void anEntryAddedAfterSigningIsRefused() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(signed)) {
            Files.writeString(zip.getPath("added.txt"), "added after the signature");
        }

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("added.txt"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0295")
    void aSignedJarOfOtherContentThanTheUnsignedOneIsRefused() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(unsigned)) {
            Files.writeString(zip.getPath("newer.txt"), "built from other sources");
        }

        GradleException refused = assertThrows(GradleException.class, verifyTask()::verify);

        assertTrue(refused.getMessage().contains("does not hold the entries"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0296")
    void anotherCertificateThanTheExpectedOneIsRefused() {
        sign();
        VerifySignedJarTask task = verifyTask();
        task.getExpectedCertificateSha256().set("00".repeat(32));

        GradleException refused = assertThrows(GradleException.class, task::verify);

        assertTrue(refused.getMessage().contains("another certificate"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0297")
    void theExpectedFingerprintIsReadAsKeytoolPrintsIt() {
        sign();
        String printed = SignedJars.signature(signed).certificateSha256().toUpperCase(Locale.ROOT).replaceAll("(..)(?!$)", "$1:");
        VerifySignedJarTask task = verifyTask();
        task.getExpectedCertificateSha256().set(printed);

        assertDoesNotThrow(task::verify);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0112")
    void anEntryRemovedAfterSigningIsRefused() throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(unsigned)) {
            Files.writeString(zip.getPath("kept.txt"), "stays in the jar");
        }
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(signed)) {
            Files.delete(zip.getPath("a", "Main.class"));
        }

        GradleException refused = assertThrows(GradleException.class, () -> SignedJars.signature(signed));

        assertTrue(refused.getMessage().contains("lacks the signed entry a/Main.class"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0298")
    void anEntryChangedAfterSigningDoesNotMatchTheSignature() throws IOException {
        sign();
        try (FileSystem zip = FileSystems.newFileSystem(signed)) {
            Files.write(zip.getPath("a", "Main.class"), new byte[] {3, 2, 1});
        }

        GradleException refused = assertThrows(GradleException.class, () -> SignedJars.signature(signed));

        assertTrue(refused.getMessage().contains("does not match its signature"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0299")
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
    @VeridgerCase("CF-TC-SEC-0300")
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
    @VeridgerCase("CF-TC-SEC-0301")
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
    @VeridgerCase("CF-TC-SEC-0302")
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
        GradleException refusedSame = assertThrows(GradleException.class, () -> SignedJars.verifySameContent(unsigned, badDir));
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

        SignJarTask badTsaHostless = signTask("badTsaHostless", folder.resolve("test.p12").toString());
        badTsaHostless.getTimestampAuthority().set("https://@");
        assertThrows(GradleException.class, badTsaHostless::sign);

        SignJarTask badTsaUserInfo = signTask("badTsaUserInfo", folder.resolve("test.p12").toString());
        badTsaUserInfo.getTimestampAuthority().set("https://user:pass@tsa.example.com");
        assertThrows(GradleException.class, badTsaUserInfo::sign);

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

        assertLocalePinningAndEnvironmentSanitization();
    }

    // TODO-CASE a keystore, a jar and an output folder whose names hold a decomposed accent sign and verify
    @Test
    void pathsWithADecomposedAccentSignAndVerify() throws IOException {
        assumeTrue(nativeCharset().newEncoder().canEncode("Cafe\u0301"), "the file names of this system cannot hold a combining accent");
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

    /** An environment with locale options of the host and passwords left by an earlier run, in spellings that differ in case only. */
    private static Map<String, Object> staleSigningEnvironment() {
        Map<String, Object> signEnv = new LinkedHashMap<>();
        signEnv.put("JAVA_TOOL_OPTIONS", "-Duser.language=lt");
        signEnv.put("_java_options", "-Duser.language=lt -Duser.country=LT");
        signEnv.put("Jdk_Java_Options", "-Duser.language=el");
        signEnv.put("LANG", "en_US.UTF-8");
        signEnv.put("LC_ALL", "C.UTF-8");
        signEnv.put("commons_jarsigner_storepass", "STALE_LOWER");
        signEnv.put("commons_jarsigner_keypass", "STALE_LOWER_KEY");
        signEnv.put("COMMONS_JARSIGNER_KEYPASS", "STALE_UPPER");
        return signEnv;
    }

    private void assertLocalePinningAndEnvironmentSanitization() {
        List<String> signCommand = new ArrayList<>();
        Map<String, Object> signEnv = staleSigningEnvironment();
        ExecOperations signOps = recordingExecOperations(signCommand, signEnv);
        SignJarTask recordingSign = project.getTasks().register("recordingSign", RecordingSignJarTask.class, signOps).get();
        recordingSign.getUnsignedJar().set(unsigned.toFile());
        recordingSign.getOutputDirectory().set(folder.resolve("rec-signed").toFile());
        recordingSign.getKeystore().set(folder.resolve("test.p12").toString());
        recordingSign.getAlias().set("release");
        recordingSign.getStorePassword().set(PASSWORD);
        recordingSign.getKeyPassword().set(PASSWORD);
        recordingSign.getStoreType().set("PKCS12");
        recordingSign.getTimestampAuthority().set("");
        assertThrows(GradleException.class, recordingSign::sign); // fake exec writes no signed jar for sha256 step

        assertTrue(signCommand.contains("-J-Duser.language=en"), signCommand.toString());
        assertTrue(signCommand.contains("-J-Duser.country=US"), signCommand.toString());
        assertTrue(signCommand.contains("-J-Duser.script="), signCommand.toString());
        assertTrue(signCommand.contains("-J-Duser.variant="), signCommand.toString());
        assertFalse(containsKeyIgnoreCase(signEnv, "JAVA_TOOL_OPTIONS"), signEnv.keySet().toString());
        assertFalse(containsKeyIgnoreCase(signEnv, "_JAVA_OPTIONS"), signEnv.keySet().toString());
        assertFalse(containsKeyIgnoreCase(signEnv, "JDK_JAVA_OPTIONS"), signEnv.keySet().toString());
        assertEquals("en_US.UTF-8", signEnv.get("LANG"));
        assertEquals("C.UTF-8", signEnv.get("LC_ALL"));
        assertFalse(signEnv.containsKey("commons_jarsigner_storepass"), "duplicate lowercase storepass env must be removed");
        assertFalse(signEnv.containsKey("commons_jarsigner_keypass"), "duplicate lowercase keypass env must be removed");
        assertEquals(PASSWORD, signEnv.get("COMMONS_JARSIGNER_STOREPASS"));
        assertEquals(PASSWORD, signEnv.get("COMMONS_JARSIGNER_KEYPASS"));

        SignJarTask badTsaTask = signTask("signBadTsa", folder.resolve("test.p12").toString());
        badTsaTask.getTimestampAuthority().set("https://user:s3cr3t-tsa@tsa.example.com");
        GradleException tsaFailure = assertThrows(GradleException.class, badTsaTask::sign);
        assertFalse(tsaFailure.getMessage().contains("s3cr3t-tsa"), tsaFailure.getMessage());

        // Malformed TSA URLs that pass requireSafeOptionValue but fail URI.create must not leak raw URL in message or cause chain.
        for (String malformedTsa : new String[] {
                "https://tsa.example.com/s3cr3t-token-%ZZ",
                "https://tsa.example.com/[s3cr3t-bad]"}) {
            SignJarTask malformedTask = signTask("signMalformedTsa_" + Math.abs(malformedTsa.hashCode()), folder.resolve("test.p12").toString());
            malformedTask.getTimestampAuthority().set(malformedTsa);
            GradleException malformedFailure = assertThrows(GradleException.class, malformedTask::sign);
            org.junit.jupiter.api.Assertions.assertNull(malformedFailure.getCause(), "URI.create cause must be dropped to avoid echoing raw URL");
            for (Throwable t = malformedFailure; t != null; t = t.getCause()) {
                String msg = t.getMessage();
                if (msg != null) {
                    assertFalse(msg.contains("s3cr3t-token"), msg);
                    assertFalse(msg.contains("s3cr3t-bad"), msg);
                }
            }
        }

        List<String> verifyCommand = new ArrayList<>();
        Map<String, Object> verifyEnv = new LinkedHashMap<>();
        verifyEnv.put("JAVA_TOOL_OPTIONS", "-Duser.language=lt");
        verifyEnv.put("_java_options", "-Duser.language=lt -Duser.country=LT");
        verifyEnv.put("Jdk_Java_Options", "-Duser.language=el");
        verifyEnv.put("LANG", "en_US.UTF-8");
        verifyEnv.put("LC_ALL", "C.UTF-8");
        ExecOperations verifyOps = recordingExecOperations(verifyCommand, verifyEnv);
        VerifySignedJarTask recordingVerify = project.getTasks().register("recordingVerify", RecordingVerifySignedJarTask.class, verifyOps).get();
        recordingVerify.getSignedJar().set(signed.toFile());
        recordingVerify.getUnsignedJar().set(unsigned.toFile());
        recordingVerify.getExpectedCertificateSha256().set("");
        recordingVerify.verify();

        assertTrue(verifyCommand.contains("-J-Duser.language=en"), verifyCommand.toString());
        assertTrue(verifyCommand.contains("-J-Duser.country=US"), verifyCommand.toString());
        assertTrue(verifyCommand.contains("-J-Duser.script="), verifyCommand.toString());
        assertTrue(verifyCommand.contains("-J-Duser.variant="), verifyCommand.toString());
        assertFalse(containsKeyIgnoreCase(verifyEnv, "JAVA_TOOL_OPTIONS"), verifyEnv.keySet().toString());
        assertFalse(containsKeyIgnoreCase(verifyEnv, "_JAVA_OPTIONS"), verifyEnv.keySet().toString());
        assertFalse(containsKeyIgnoreCase(verifyEnv, "JDK_JAVA_OPTIONS"), verifyEnv.keySet().toString());
        assertEquals("en_US.UTF-8", verifyEnv.get("LANG"));
        assertEquals("C.UTF-8", verifyEnv.get("LC_ALL"));
    }

    private static boolean containsKeyIgnoreCase(Map<String, Object> map, String target) {
        return map.keySet().stream().anyMatch(target::equalsIgnoreCase);
    }

    private static ExecOperations recordingExecOperations(List<String> capturedCommand, Map<String, Object> capturedEnv) {
        ExecSpec spec = (ExecSpec) java.lang.reflect.Proxy.newProxyInstance(
                ExecSpec.class.getClassLoader(),
                new Class<?>[] {ExecSpec.class},
                (_, method, args) -> {
                    switch (method.getName()) {
                        case "commandLine" -> {
                            capturedCommand.clear();
                            if (args != null && args.length == 1 && args[0] instanceof Iterable<?> iterable) {
                                iterable.forEach(item -> capturedCommand.add(String.valueOf(item)));
                            } else if (args != null && args.length == 1 && args[0] instanceof Object[] array) {
                                for (Object item : array) {
                                    capturedCommand.add(String.valueOf(item));
                                }
                            }
                            return null;
                        }
                        case "getEnvironment" -> {
                            return capturedEnv;
                        }
                        case "environment" -> {
                            if (args != null && args.length == 2) {
                                capturedEnv.put(String.valueOf(args[0]), args[1]);
                            }
                            return null;
                        }
                        default -> throw new UnsupportedOperationException("Unexpected ExecSpec call: " + method.getName());
                    }
                });
        ExecResult ok = new ExecResult() {
            @Override
            public int getExitValue() {
                return 0;
            }

            @Override
            public ExecResult assertNormalExitValue() {
                return this;
            }

            @Override
            public ExecResult rethrowFailure() {
                return this;
            }
        };
        return new ExecOperations() {
            @Override
            public ExecResult exec(Action<? super ExecSpec> action) {
                action.execute(spec);
                return ok;
            }

            @Override
            public ExecResult javaexec(Action<? super JavaExecSpec> action) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** Test subclass that intercepts {@link #getExecOperations()} without invoking an external process. */
    public abstract static class RecordingSignJarTask extends SignJarTask {
        private final ExecOperations recordingOps;

        @javax.inject.Inject
        public RecordingSignJarTask(ExecOperations recordingOps) {
            this.recordingOps = recordingOps;
        }

        @Override
        protected @org.jspecify.annotations.NonNull ExecOperations getExecOperations() {
            return recordingOps;
        }
    }

    /** Test subclass that intercepts {@link #getExecOperations()} without invoking an external process. */
    public abstract static class RecordingVerifySignedJarTask extends VerifySignedJarTask {
        private final ExecOperations recordingOps;

        @javax.inject.Inject
        public RecordingVerifySignedJarTask(ExecOperations recordingOps) {
            this.recordingOps = recordingOps;
        }

        @Override
        protected @org.jspecify.annotations.NonNull ExecOperations getExecOperations() {
            return recordingOps;
        }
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
