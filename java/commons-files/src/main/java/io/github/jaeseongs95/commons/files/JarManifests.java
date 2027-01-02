// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** What the manifest of a JAR file says, read without following a link and without trusting its size. No signature is checked. */
public final class JarManifests {
    private JarManifests() {
    }

    /**
     * The {@code Implementation-Version} of the manifest.
     *
     * @param jar a JAR on the default file system
     * @param maxBytes the most bytes the manifest may have
     * @return the version without blanks around it, or empty when the JAR has no manifest or its manifest names none
     * @throws IllegalArgumentException when {@code maxBytes} is negative or {@link Integer#MAX_VALUE}
     * @throws IOException when the JAR is a link, is below one, is no regular file or cannot be read as a zip file, or the manifest is larger than {@code maxBytes}
     */
    public static Optional<String> implementationVersion(Path jar, int maxBytes) throws IOException {
        if (maxBytes < 0 || maxBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxBytes must be at least 0 and below Integer.MAX_VALUE: " + maxBytes);
        }
        PathGuards.requireNoLinkAncestors(jar);
        if (!PathGuards.requireNotLink(jar).isRegularFile()) {
            throw new IOException("the JAR file is not a regular file: " + jar);
        }
        // java.util.zip opens by path, not by a handle, so whoever can swap the file after the check above can change what is read.
        try (ZipFile archive = new ZipFile(jar.toFile())) {
            ZipEntry entry = archive.getEntry(JarFile.MANIFEST_NAME);
            if (entry == null) {
                return Optional.empty();
            }
            String version = manifest(archive, entry, maxBytes).getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
            return Optional.ofNullable(version).map(String::strip);
        }
    }

    private static Manifest manifest(ZipFile archive, ZipEntry entry, int maxBytes) throws IOException {
        try (InputStream stream = archive.getInputStream(entry)) {
            byte[] bytes = stream.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw new IOException("the JAR manifest is larger than " + maxBytes + " bytes");
            }
            return new Manifest(new ByteArrayInputStream(bytes));
        }
    }
}
