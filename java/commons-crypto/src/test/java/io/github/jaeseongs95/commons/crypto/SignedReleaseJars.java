// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.List;
import java.util.UUID;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipFile;

import jdk.security.jarsigner.JarSigner;

/** Release jars for tests: a key made by the JDK's keytool, and jars signed by the JDK's signer. */
public final class SignedReleaseJars {
    private static final char[] PASSWORD = "test-password".toCharArray();

    private final Path folder;
    private final KeyStore.PrivateKeyEntry key;

    private SignedReleaseJars(Path folder, KeyStore.PrivateKeyEntry key) {
        this.folder = folder;
        this.key = key;
    }

    /** A signer of its own, in a key store in {@code folder}. */
    public static SignedReleaseJars in(Path folder) throws IOException, InterruptedException, GeneralSecurityException {
        Path store = Files.createDirectories(folder).resolve(UUID.randomUUID() + ".p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process made = new ProcessBuilder(List.of(keytool, "-genkeypair", "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass", new String(PASSWORD), "-alias", "release",
                "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=test release", "-validity", "2")).inheritIO().start();
        if (made.waitFor() != 0) {
            throw new IOException("keytool failed");
        }
        KeyStore keys = KeyStore.getInstance(store.toFile(), PASSWORD);
        return new SignedReleaseJars(folder, (KeyStore.PrivateKeyEntry) keys.getEntry("release", new KeyStore.PasswordProtection(PASSWORD)));
    }

    /** The DER form of the signing certificate. */
    public byte[] certificate() throws GeneralSecurityException {
        return key.getCertificate().getEncoded();
    }

    public Path unsigned(String version) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, version);
        Path jar = folder.resolve("unsigned-" + UUID.randomUUID() + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            entry(out, "a.txt", "content");
        }
        return jar;
    }

    public Path signed(String version) throws IOException, GeneralSecurityException {
        Path jar = folder.resolve("signed-" + UUID.randomUUID() + ".jar");
        JarSigner signer = new JarSigner.Builder(key.getPrivateKey(), CertificateFactory.getInstance("X.509").generateCertPath(List.of(key.getCertificateChain()))).build();
        try (ZipFile source = new ZipFile(unsigned(version).toFile()); OutputStream out = Files.newOutputStream(jar)) {
            signer.sign(source, out);
        }
        return jar;
    }

    /** {@code source} signed once more by this signer, whose signature files carry {@code name}. */
    public Path signedAs(Path source, String name) throws IOException, GeneralSecurityException {
        Path jar = folder.resolve("signed-" + name + "-" + UUID.randomUUID() + ".jar");
        JarSigner signer = new JarSigner.Builder(key.getPrivateKey(), CertificateFactory.getInstance("X.509").generateCertPath(List.of(key.getCertificateChain())))
                .signerName(name).build();
        try (ZipFile zip = new ZipFile(source.toFile()); OutputStream out = Files.newOutputStream(jar)) {
            signer.sign(zip, out);
        }
        return jar;
    }

    public static void entry(JarOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }
}
