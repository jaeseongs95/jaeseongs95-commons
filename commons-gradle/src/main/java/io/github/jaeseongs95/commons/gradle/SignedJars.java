// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;

/**
 * What a signed jar holds, read with the JDK's jar verifier. {@code jarsigner -verify} ends with 0 for a jar that is not signed or that has unsigned entries, so its exit code alone says
 * nothing about them (<a href="https://docs.oracle.com/en/java/javase/25/docs/specs/man/jarsigner.html">jarsigner reference</a>, exit codes and warnings): every entry is read and asked for its signer here.
 */
public final class SignedJars {
    /** The files a signature adds, directly in META-INF: <a href="https://docs.oracle.com/en/java/javase/25/docs/specs/jar/jar.html#signed-jar-file">JAR file specification, signed JAR file</a> */
    private static final Pattern SIGNATURE_FILE = Pattern.compile("META-INF/([^/]*\\.(SF|DSA|RSA|EC)|SIG-[^/]*)");

    private SignedJars() {
    }

    /** The one signer of a jar: the SHA-256 of its certificate in lower-case hex and whether a timestamp authority dated the signature. */
    public record Signature(String certificateSha256, boolean timestamped) {
    }

    /** The signer of a jar in which every entry is signed, by the same certificate. */
    public static Signature signature(Path jar) {
        Set<Signature> signers = new LinkedHashSet<>();
        try (JarFile file = new JarFile(jar.toFile(), true)) {
            Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || isSignatureData(entry.getName())) {
                    continue;
                }
                // The signers of an entry are known when it has been read to its end, which is also when a changed entry fails.
                try (InputStream in = file.getInputStream(entry)) {
                    in.transferTo(OutputStream.nullOutputStream());
                }
                CodeSigner[] found = entry.getCodeSigners();
                if (found == null) {
                    throw new GradleException(jar.getFileName() + " is not signed: entry " + entry.getName() + " has no signer");
                }
                for (CodeSigner signer : found) {
                    signers.add(new Signature(sha256(signer.getSignerCertPath().getCertificates().getFirst().getEncoded()), signer.getTimestamp() != null));
                }
            }
        } catch (SecurityException changed) {
            throw new GradleException(jar.getFileName() + " does not match its signature: " + changed.getMessage(), changed);
        } catch (IOException | CertificateEncodingException unreadable) {
            throw new GradleException("cannot read " + jar, unreadable);
        }
        if (signers.size() != 1) {
            throw new GradleException(jar.getFileName() + (signers.isEmpty() ? " holds no signed entry" : " is signed by more than one signer"));
        }
        return signers.iterator().next();
    }

    /**
     * Fails unless the signed jar holds what the unsigned one does: the same entries with the same bytes and the same main manifest attributes. The signature's own files and the digests
     * the signature writes into the manifest are what signing adds. The unsigned jar is the reproducible one, so this ties the signed file to what anyone can build from the source.
     */
    public static void requireSameContent(Path unsigned, Path signed) {
        try (JarFile before = new JarFile(unsigned.toFile(), false); JarFile after = new JarFile(signed.toFile(), false)) {
            Set<String> expected = contentNames(before);
            Set<String> actual = contentNames(after);
            if (!expected.equals(actual)) {
                throw new GradleException(signed.getFileName() + " does not hold the entries of the unsigned jar");
            }
            for (String name : expected) {
                try (InputStream one = before.getInputStream(before.getEntry(name)); InputStream other = after.getInputStream(after.getEntry(name))) {
                    if (!Arrays.equals(one.readAllBytes(), other.readAllBytes())) {
                        throw new GradleException(signed.getFileName() + " differs from the unsigned jar in " + name);
                    }
                }
            }
            if (before.getManifest() == null || after.getManifest() == null || !before.getManifest().getMainAttributes().equals(after.getManifest().getMainAttributes())) {
                throw new GradleException(signed.getFileName() + " does not have the manifest attributes of the unsigned jar");
            }
        } catch (IOException unreadable) {
            throw new GradleException("cannot compare " + unsigned + " with " + signed, unreadable);
        }
    }

    /** The SHA-256 of a file in lower-case hex. */
    public static String sha256(Path file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[65536];
                for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new GradleException("cannot hash " + file, e);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isSignatureData(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.equals(JarFile.MANIFEST_NAME) || SIGNATURE_FILE.matcher(upper).matches();
    }

    private static Set<String> contentNames(JarFile jar) {
        Set<String> names = new TreeSet<>();
        jar.stream().filter(entry -> !entry.isDirectory() && !isSignatureData(entry.getName())).forEach(entry -> names.add(entry.getName()));
        return names;
    }
}
