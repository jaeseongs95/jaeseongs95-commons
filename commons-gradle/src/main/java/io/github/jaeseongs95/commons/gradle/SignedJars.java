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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import org.gradle.api.GradleException;
import org.jspecify.annotations.Nullable;

/**
 * What a signed jar holds, read with the JDK's jar verifier. {@code jarsigner -verify} ends with 0 for a jar that is not signed or that has unsigned entries, so its exit code alone says
 * nothing about them (<a href="https://docs.oracle.com/en/java/javase/25/docs/specs/man/jarsigner.html">jarsigner reference</a>, exit codes and warnings): every entry is read and asked for its signer here.
 */
public final class SignedJars {
    private static final String META_INF = "META-INF/";
    private static final int COMPARE_BUFFER_SIZE = 8192;

    private SignedJars() {
    }

    /**
     * The one signer of a jar: the SHA-256 of its certificate in lower-case hex and whether a timestamp authority dated the signature.
     *
     * @param certificateSha256 lower-case SHA-256 hex digest of the signing certificate
     * @param timestamped whether the signature carries a timestamp
     */
    public record Signature(String certificateSha256, boolean timestamped) {
    }

    /**
     * Verifies that every content entry in {@code jar} is signed by the same single certificate and rejects duplicate entries, non-empty directory entries,
     * and unverified or unmatched signature metadata.
     *
     * @param jar path to the signed JAR file
     * @return the single signer of the JAR
     * @throws GradleException if the JAR is unsigned, has duplicate or malformed entries, has unmatched signature metadata, is signed by multiple signers, or fails verification
     */
    public static Signature signature(Path jar) {
        Set<Signature> signers = new LinkedHashSet<>();
        MetadataCounts metadata = new MetadataCounts();
        try (JarFile file = new JarFile(jar.toFile(), true)) {
            for (JarEntry entry : uniqueEntries(file, jar)) {
                if (entry.isDirectory()) {
                    requireEmptyDirectory(file, entry, jar);
                    continue;
                }
                if (metadata.consumeIfSignatureMetadata(entry.getName(), jar)) {
                    continue;
                }
                // The signers of an entry are known when it has been read to its end, which is also when a changed entry fails.
                try (InputStream in = file.getInputStream(entry)) {
                    in.transferTo(OutputStream.nullOutputStream());
                }
                recordSigners(jar, entry, signers);
            }
        } catch (SecurityException changed) {
            throw new GradleException(jar.getFileName() + " does not match its signature: " + changed.getMessage(), changed);
        } catch (IOException | CertificateEncodingException unreadable) {
            throw new GradleException("cannot read " + jar, unreadable);
        }
        Signature signer = singleSigner(jar, signers);
        metadata.requireSingleMatchedPair(jar);
        return signer;
    }

    /**
     * Opens {@code signed} once in verification mode, verifies that every content entry is signed by a single certificate and matches {@code unsigned} byte-for-byte with identical main
     * manifest attributes, and rejects duplicate entries, non-empty directory entries, and unverified or unmatched signature metadata.
     *
     * @param unsigned path to the reproducible unsigned JAR
     * @param signed path to the signed JAR
     * @return the verified single signer of {@code signed}
     * @throws GradleException if signature verification fails, entries or bytes differ, manifest attributes differ, or duplicate/malformed entries exist
     */
    public static Signature verifySameContent(Path unsigned, Path signed) {
        Set<Signature> signers = new LinkedHashSet<>();
        MetadataCounts metadata = new MetadataCounts();
        try (JarFile before = new JarFile(unsigned.toFile(), false); JarFile after = new JarFile(signed.toFile(), true)) {
            Map<String, JarEntry> expected = contentEntries(before, unsigned, false);
            Set<String> actual = new LinkedHashSet<>();
            String firstDiff = null;
            for (JarEntry entry : uniqueEntries(after, signed)) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    requireEmptyDirectory(after, entry, signed);
                    continue;
                }
                if (metadata.consumeIfSignatureMetadata(name, signed)) {
                    continue;
                }
                actual.add(name);
                JarEntry expectedEntry = expected.get(name);
                if (expectedEntry != null) {
                    try (InputStream one = before.getInputStream(expectedEntry); InputStream other = after.getInputStream(entry)) {
                        if (bytesDiffer(one, other)) {
                            // Drain the signed stream so JarFile finishes verifying its digest and attaches signers.
                            other.transferTo(OutputStream.nullOutputStream());
                            if (firstDiff == null) {
                                firstDiff = name;
                            }
                        }
                    }
                } else {
                    try (InputStream in = after.getInputStream(entry)) {
                        in.transferTo(OutputStream.nullOutputStream());
                    }
                }
                recordSigners(signed, entry, signers);
            }
            Signature signer = singleSigner(signed, signers);
            metadata.requireSingleMatchedPair(signed);
            if (!expected.keySet().equals(actual)) {
                throw new GradleException(signed.getFileName() + " does not hold the entries of the unsigned jar");
            }
            if (firstDiff != null) {
                throw new GradleException(signed.getFileName() + " differs from the unsigned jar in " + firstDiff);
            }
            requireSameMainManifest(before, after, signed);
            return signer;
        } catch (SecurityException changed) {
            throw new GradleException(signed.getFileName() + " does not match its signature: " + changed.getMessage(), changed);
        } catch (IOException | CertificateEncodingException unreadable) {
            throw new GradleException("cannot compare " + unsigned + " with " + signed, unreadable);
        }
    }

    /**
     * Fails unless the signed jar holds what the unsigned one does: the same entries with the same bytes and the same main manifest attributes. The signature's own files and the digests
     * the signature writes into the manifest are what signing adds. The unsigned jar is the reproducible one, so this ties the signed file to what anyone can build from the source.
     *
     * @param unsigned path to the unsigned JAR
     * @param signed path to the signed JAR
     * @throws GradleException if entries, entry bytes, or main manifest attributes differ, or duplicate/malformed entries exist
     */
    public static void requireSameContent(Path unsigned, Path signed) {
        try (JarFile before = new JarFile(unsigned.toFile(), false); JarFile after = new JarFile(signed.toFile(), true)) {
            Map<String, JarEntry> expected = contentEntries(before, unsigned, false);
            Map<String, JarEntry> actual = contentEntries(after, signed, true);
            if (!expected.keySet().equals(actual.keySet())) {
                throw new GradleException(signed.getFileName() + " does not hold the entries of the unsigned jar");
            }
            for (Map.Entry<String, JarEntry> entry : expected.entrySet()) {
                String name = entry.getKey();
                try (InputStream one = before.getInputStream(entry.getValue()); InputStream other = after.getInputStream(actual.get(name))) {
                    if (bytesDiffer(one, other)) {
                        throw new GradleException(signed.getFileName() + " differs from the unsigned jar in " + name);
                    }
                }
            }
            requireSameMainManifest(before, after, signed);
        } catch (SecurityException changed) {
            throw new GradleException(signed.getFileName() + " does not match its signature: " + changed.getMessage(), changed);
        } catch (IOException unreadable) {
            throw new GradleException("cannot compare " + unsigned + " with " + signed, unreadable);
        }
    }

    /**
     * Computes the SHA-256 digest of {@code file} in lower-case hex.
     *
     * @param file path to hash
     * @return lower-case 64-character hex digest
     * @throws GradleException if the file cannot be read or hashed
     */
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

    private static void recordSigners(Path jar, JarEntry entry, Set<Signature> signers) throws CertificateEncodingException {
        CodeSigner[] found = entry.getCodeSigners();
        if (found == null) {
            throw new GradleException(jar.getFileName() + " is not signed: entry " + entry.getName() + " has no signer");
        }
        if (found.length != 1) {
            throw new GradleException(jar.getFileName() + " is signed by more than one signer on entry " + entry.getName());
        }
        CodeSigner signer = found[0];
        signers.add(new Signature(sha256(signer.getSignerCertPath().getCertificates().getFirst().getEncoded()), signer.getTimestamp() != null));
    }

    private static Signature singleSigner(Path jar, Set<Signature> signers) {
        if (signers.size() != 1) {
            throw new GradleException(jar.getFileName() + (signers.isEmpty() ? " holds no signed entry" : " is signed by more than one signer"));
        }
        return signers.iterator().next();
    }

    private static void requireEmptyDirectory(JarFile file, JarEntry entry, Path jar) throws IOException {
        try (InputStream in = file.getInputStream(entry)) {
            if (in.read() != -1) {
                throw new GradleException(jar.getFileName() + " has a non-empty directory entry: " + entry.getName());
            }
        }
    }

    private static void requireSameMainManifest(JarFile before, JarFile after, Path signed) throws IOException {
        Manifest beforeManifest = before.getManifest();
        Manifest afterManifest = after.getManifest();
        if (beforeManifest == null || afterManifest == null || !beforeManifest.getMainAttributes().equals(afterManifest.getMainAttributes())) {
            throw new GradleException(signed.getFileName() + " does not have the manifest attributes of the unsigned jar");
        }
    }

    private static boolean bytesDiffer(InputStream one, InputStream other) throws IOException {
        byte[] left = new byte[COMPARE_BUFFER_SIZE];
        byte[] right = new byte[COMPARE_BUFFER_SIZE];
        int leftPos = 0;
        int leftLen = 0;
        int rightPos = 0;
        int rightLen = 0;
        while (true) {
            if (leftPos == leftLen) {
                leftPos = 0;
                leftLen = one.read(left);
            }
            if (rightPos == rightLen) {
                rightPos = 0;
                rightLen = other.read(right);
            }
            if (leftLen < 0 && rightLen < 0) {
                return false;
            }
            if (leftLen < 0 || rightLen < 0) {
                return true;
            }
            int count = Math.min(leftLen - leftPos, rightLen - rightPos);
            if (!Arrays.equals(left, leftPos, leftPos + count, right, rightPos, rightPos + count)) {
                return true;
            }
            leftPos += count;
            rightPos += count;
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class MetadataCounts {
        private int manifestCount;
        private final List<String> sfStems = new ArrayList<>();
        private final List<String> blockStems = new ArrayList<>();

        boolean consumeIfSignatureMetadata(String entryName, Path jar) {
            String metaChild = directMetaInfChild(entryName);
            if (metaChild == null) {
                return false;
            }
            if (metaChild.equals("MANIFEST.MF")) {
                manifestCount++;
                if (manifestCount > 1) {
                    throw new GradleException(jar.getFileName() + " has multiple manifest entries");
                }
                return true;
            }
            String sfStem = signatureFileStem(metaChild);
            if (sfStem != null) {
                sfStems.add(sfStem);
                return true;
            }
            String blockStem = signatureBlockStem(metaChild);
            if (blockStem != null) {
                blockStems.add(blockStem);
                return true;
            }
            return false;
        }

        void requireSingleMatchedPair(Path jar) {
            if (manifestCount != 1 || sfStems.size() != 1 || blockStems.size() != 1
                    || !sfStems.getFirst().equals(blockStems.getFirst())) {
                throw new GradleException(jar.getFileName() + " has unverified or unmatched signature metadata");
            }
        }
    }

    private static @Nullable String directMetaInfChild(String entryName) {
        String upper = entryName.toUpperCase(Locale.ROOT);
        if (!upper.startsWith(META_INF)) {
            return null;
        }
        String rest = upper.substring(META_INF.length());
        return rest.indexOf('/') >= 0 ? null : rest;
    }

    private static @Nullable String signatureFileStem(String upperMetaChild) {
        return upperMetaChild.endsWith(".SF") && upperMetaChild.length() > 3
                ? upperMetaChild.substring(0, upperMetaChild.length() - 3) : null;
    }

    private static @Nullable String signatureBlockStem(String upperMetaChild) {
        if (upperMetaChild.endsWith(".RSA") || upperMetaChild.endsWith(".DSA")) {
            return upperMetaChild.length() > 4 ? upperMetaChild.substring(0, upperMetaChild.length() - 4) : null;
        }
        if (upperMetaChild.endsWith(".EC")) {
            return upperMetaChild.length() > 3 ? upperMetaChild.substring(0, upperMetaChild.length() - 3) : null;
        }
        return null;
    }

    private static List<JarEntry> uniqueEntries(JarFile file, Path jar) {
        List<JarEntry> collected = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Enumeration<JarEntry> entries = file.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!seen.add(entry.getName())) {
                throw new GradleException(jar.getFileName() + " has duplicate entry: " + entry.getName());
            }
            collected.add(entry);
        }
        return collected;
    }

    private static Map<String, JarEntry> contentEntries(JarFile jar, Path path, boolean signed) throws IOException {
        Map<String, JarEntry> content = new TreeMap<>();
        MetadataCounts metadata = new MetadataCounts();
        for (JarEntry entry : uniqueEntries(jar, path)) {
            if (entry.isDirectory()) {
                requireEmptyDirectory(jar, entry, path);
                continue;
            }
            String name = entry.getName();
            if (signed) {
                if (metadata.consumeIfSignatureMetadata(name, path)) {
                    continue;
                }
            } else if (JarFile.MANIFEST_NAME.equalsIgnoreCase(name)) {
                continue;
            }
            content.put(name, entry);
        }
        if (signed && (!metadata.sfStems.isEmpty() || !metadata.blockStems.isEmpty())) {
            metadata.requireSingleMatchedPair(path);
        }
        return content;
    }
}
