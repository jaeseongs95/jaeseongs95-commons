// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/** {@link JarCopier#temporaryFiles()}. */
final class TemporaryJarCopier implements JarCopier {
    @Override
    public Path copy(Path source) throws IOException {
        Path name = Objects.requireNonNull(source.getFileName(), "a jar has a file name");
        Path copy = Files.createTempDirectory("jdbc-driver-").resolve(name.toString());
        boolean made = false;
        try {
            read(source, copy);
            made = true;
            return copy;
        } finally {
            if (!made) {
                discard(copy);
            }
        }
    }

    /** One open channel; the path's attributes before and after the read tell whether the file stayed the same one while it was read. */
    private static void read(Path source, Path copy) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(source, StandardOpenOption.READ)) {
            BasicFileAttributes before = Files.readAttributes(source, BasicFileAttributes.class);
            if (!before.isRegularFile()) {
                throw new IOException(source + " is not a regular file.");
            }
            long length;
            try (InputStream in = Channels.newInputStream(channel); OutputStream out = Files.newOutputStream(copy)) {
                length = in.transferTo(out);
            }
            BasicFileAttributes after = Files.readAttributes(source, BasicFileAttributes.class);
            if (!Objects.equals(before.fileKey(), after.fileKey()) || before.size() != after.size() || length != after.size()
                    || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
                throw new IOException(source + " changed while it was read.");
            }
        }
    }

    @Override
    public void discard(Path copy) throws IOException {
        Files.deleteIfExists(copy);
        Path folder = copy.getParent();
        if (folder != null) {
            Files.deleteIfExists(folder);
        }
    }
}
