// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.cert.CertificateEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.jspecify.annotations.Nullable;

/**
 * The signature of a release jar, read with the JDK's jar verifier (<a href="https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/jar/JarFile.html">JarFile</a>): every
 * entry is read to its end, which is when its digest is checked and its signers are known. The verifier alone accepts an unsigned or partly signed jar, so the signers are asked for
 * here: one certificate, the same, signs every entry. Nor does it miss an entry that was taken out of a signed jar, so every entry that the manifest has a digest of is asked for. An update is taken only when that certificate is the one of the running release, so no fingerprint is built in.
 */
public final class ReleaseJarSignature {
    private static final String META_INF = "META-INF/";

    @FunctionalInterface
    interface JarOpener {
        JarFile open(Path jar, boolean verify) throws IOException;
    }

    private ReleaseJarSignature() {
    }

    /**
     * Reads and verifies the jar and returns the signing certificate if the jar is wholly signed by one certificate.
     *
     * @param jar the path to the jar file
     * @return the DER form of the one certificate that signed every entry; empty when no entry is signed
     * @throws JarSignatureException {@link JarSignatureException.Refusal#NOT_SIGNED} when some entries are unsigned or missing, when entries differ in their signer or have more than one,
     *     when duplicate entries, non-empty directory entries, or unmatched/extra signature metadata exist, or when an entry does not match its signature
     * @throws IOException when the jar cannot be read
     * @throws NullPointerException when {@code jar} is null
     */
    public static Optional<byte[]> signer(Path jar) throws IOException {
        Objects.requireNonNull(jar, "jar");
        try (JarFile file = new JarFile(jar.toFile(), true)) {
            return signerOf(file);
        } catch (SecurityException altered) {
            throw altered(altered);
        }
    }

    /**
     * Verifies that {@code jar} is wholly signed by {@code certificate} and declares {@code version} as its {@code Implementation-Version}.
     * The jar is opened once, so that the version is read from the same bytes whose signature was checked.
     *
     * @param jar the path to the jar file
     * @param certificate the DER form of the certificate of the running release
     * @param version the expected {@code Implementation-Version} manifest attribute
     * @throws JarSignatureException {@link JarSignatureException.Refusal#NOT_SIGNED} for a jar that is not wholly signed by one certificate,
     *     {@link JarSignatureException.Refusal#OTHER_SIGNER} when that certificate is another one
     * @throws IOException when the jar cannot be read or is not the release of {@code version}, so that an older signed release served under a newer name is refused
     * @throws NullPointerException when {@code jar}, {@code certificate}, or {@code version} is null
     */
    public static void verify(Path jar, byte[] certificate, String version) throws IOException {
        verify(jar, certificate, version, (path, verify) -> new JarFile(path.toFile(), verify));
    }

    static void verify(Path jar, byte[] certificate, String version, JarOpener opener) throws IOException {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(certificate, "certificate");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(opener, "opener");
        try (JarFile file = opener.open(jar, true)) {
            // Held for the whole check: the JarFile keeps its manifest only softly and would read it from the file again.
            Manifest manifest = file.getManifest();
            byte[] found = signerOf(file).orElseThrow(() -> notSigned("The jar is not signed.", null));
            if (!Arrays.equals(certificate, found)) {
                throw new JarSignatureException(JarSignatureException.Refusal.OTHER_SIGNER, "The jar is signed by another certificate than the running release.");
            }
            String named = manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
            if (!version.equals(named)) {
                throw new IOException("The jar is not the signed release " + version + " (its version: " + named + ").");
            }
        } catch (SecurityException altered) {
            throw altered(altered);
        }
    }

    /** {@link #signer} of a jar already opened with verification. */
    private static Optional<byte[]> signerOf(JarFile file) throws IOException {
        Enumeration<JarEntry> entries = file.entries();
        Set<String> seen = new HashSet<>();
        List<String> sfStems = new ArrayList<>();
        List<String> blockStems = new ArrayList<>();
        int manifestCount = 0;
        byte[] certificate = null;
        int unsigned = 0;
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!seen.add(entry.getName())) {
                throw notSigned("The jar contains a duplicate entry: " + entry.getName(), null);
            }
            if (entry.isDirectory()) {
                try (InputStream in = file.getInputStream(entry)) {
                    if (in.read() != -1) {
                        throw notSigned("The directory entry " + entry.getName() + " contains data.", null);
                    }
                }
                continue;
            }
            String metaChild = directMetaInfChild(entry.getName());
            if (metaChild != null) {
                if (metaChild.equals("MANIFEST.MF")) {
                    manifestCount++;
                    if (manifestCount > 1) {
                        throw notSigned("The jar contains multiple manifest entries.", null);
                    }
                    continue;
                }
                String sfStem = signatureFileStem(metaChild);
                if (sfStem != null) {
                    sfStems.add(sfStem);
                    continue;
                }
                String blockStem = signatureBlockStem(metaChild);
                if (blockStem != null) {
                    blockStems.add(blockStem);
                    continue;
                }
            }
            try (InputStream in = file.getInputStream(entry)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            CodeSigner[] signers = entry.getCodeSigners();
            if (signers == null) {
                unsigned++;
            } else if (signers.length != 1) {
                throw notSigned("The entry " + entry.getName() + " has more than one signer.", null);
            } else {
                byte[] found = encoded(signers[0]);
                if (certificate != null && !Arrays.equals(certificate, found)) {
                    throw notSigned("The entry " + entry.getName() + " is signed by another certificate than the entries before it.", null);
                }
                certificate = found;
            }
        }
        if (certificate != null && unsigned > 0) {
            throw notSigned(unsigned + " entries of the jar are not signed.", null);
        }
        if (certificate == null) {
            if (!sfStems.isEmpty() || !blockStems.isEmpty()) {
                throw notSigned("The jar contains unverified signature metadata.", null);
            }
            return Optional.empty();
        }
        if (manifestCount != 1 || sfStems.size() != 1 || blockStems.size() != 1
                || !sfStems.getFirst().equals(blockStems.getFirst())) {
            throw notSigned("The jar contains unverified or unmatched signature metadata.", null);
        }
        requireListedEntries(file.getManifest(), seen);
        return Optional.of(certificate);
    }

    /** The verifier checks the entries that are there, so one that was removed after signing is found only by asking for each that the manifest lists with a digest. */
    private static void requireListedEntries(@Nullable Manifest manifest, Set<String> present) throws JarSignatureException {
        if (manifest == null) {
            throw notSigned("The jar has no manifest that lists its entries.", null);
        }
        for (Map.Entry<String, Attributes> listed : manifest.getEntries().entrySet()) {
            boolean digested = listed.getValue().keySet().stream().anyMatch(name -> name.toString().toUpperCase(Locale.ROOT).endsWith("-DIGEST"));
            if (digested && !present.contains(listed.getKey())) {
                throw notSigned("The signed entry " + listed.getKey() + " is missing from the jar.", null);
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

    private static byte[] encoded(CodeSigner signer) throws IOException {
        try {
            return signer.getSignerCertPath().getCertificates().getFirst().getEncoded();
        } catch (CertificateEncodingException unreadable) {
            throw notSigned("A signer certificate of the jar cannot be read.", unreadable);
        }
    }

    /** The JDK reports content that does not match its signature only by a SecurityException. */
    private static JarSignatureException altered(SecurityException altered) {
        return notSigned("The jar does not match its signature: " + altered.getMessage(), altered);
    }

    private static JarSignatureException notSigned(String message, @Nullable Throwable cause) {
        return new JarSignatureException(JarSignatureException.Refusal.NOT_SIGNED, message, cause);
    }
}
