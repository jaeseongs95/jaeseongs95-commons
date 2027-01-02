// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * The process of {@link DriverCopyAtExitTest}: it loads the driver of the jar {@code args[0]} from temporary copies, closes it, puts a file of its own where the copy was and
 * writes that path to {@code args[1]}.
 */
public final class DriverCopyAtExitProgram {
    private DriverCopyAtExitProgram() {
    }

    static void main(String[] args) throws IOException {
        Path jar = Path.of(args[0]);
        List<Path> copied = new ArrayList<>();
        DriverCopies files = DriverCopies.temporaryFiles();
        DriverCopies recording = recording(files, copied);
        String digest;
        try (InputStream in = Files.newInputStream(jar)) {
            digest = HexFormat.of().formatHex(Digests.sha256(in));
        }
        try (JdbcDrivers drivers = new JdbcDrivers("at-exit", recording)) {
            drivers.load(new DriverRequest(List.of(new PinnedJar(jar, digest)), FakeJdbcDriver.class.getName(), null)).close();
        }
        Path copy = copied.getFirst();
        Files.createDirectories(Objects.requireNonNull(copy.getParent()));
        Files.writeString(copy, "kept");
        Files.writeString(Path.of(args[1]), copy.toString());
    }

    /** The temporary files, with each copy they give noted in {@code copied}. */
    private static DriverCopies recording(DriverCopies files, List<Path> copied) {
        return new DriverCopies() {
            @Override
            public Path newFolder() throws IOException {
                return files.newFolder();
            }

            @Override
            public Path newFile(Path folder, String name) throws IOException {
                Path copy = files.newFile(folder, name);
                copied.add(copy);
                return copy;
            }

            @Override
            public void discard(Path fileOrFolder) throws IOException {
                files.discard(fileOrFolder);
            }
        };
    }
}
