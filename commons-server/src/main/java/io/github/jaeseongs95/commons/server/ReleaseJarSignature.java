// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.cert.CertificateEncodingException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Optional;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * The signature of a release jar, read with the JDK's jar verifier (<a href="https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/jar/JarFile.html">JarFile</a>): every
 * entry is read to its end, which is when its digest is checked and its signers are known. The verifier alone accepts an unsigned or partly signed jar, so the signers are asked for
 * here: one certificate, the same, signs every entry. An update is taken only when that certificate is the one of the running release, so no fingerprint is built in.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ReleaseJarSignature {
    /** The signature's own files, directly in META-INF (JAR File Specification, "Signed JAR File"). */
    private static final Pattern SIGNATURE_FILE = Pattern.compile("META-INF/(MANIFEST\\.MF|[^/]*\\.(SF|DSA|RSA|EC)|SIG-[^/]*)");

    /**
     * @return the DER form of the one certificate that signed every entry; empty when no entry is signed
     * @throws JarSignatureException NOT_SIGNED when some entries are unsigned, when entries differ in their signer or have more than one, or when one does not match its signature
     */
    public static Optional<byte[]> signer(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile(), true)) {
            return signerOf(file);
        } catch (SecurityException altered) {
            throw altered(altered);
        }
    }

    /**
     * The jar is opened once, so that the version is read from the same bytes whose signature was checked.
     *
     * @param certificate the DER form of the certificate of the running release
     * @throws JarSignatureException NOT_SIGNED for a jar that is not wholly signed by one certificate, OTHER_SIGNER when that certificate is another one
     * @throws IOException when the jar is not the release of {@code version}, so that an older signed release served under a newer name is refused
     */
    public static void verify(Path jar, byte[] certificate, String version) throws IOException {
        try (JarFile file = new JarFile(jar.toFile(), true)) {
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
        byte[] certificate = null;
        int unsigned = 0;
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.isDirectory() || SIGNATURE_FILE.matcher(entry.getName().toUpperCase(Locale.ROOT)).matches()) {
                continue;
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
        return Optional.ofNullable(certificate);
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
