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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The signing of a jar with the JDK's own programs: a key made here by {@code keytool}, the jar signed by {@link SignJarTask} and judged by the task that verifies.
 * Nothing of a real release key is used.
 */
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
}
