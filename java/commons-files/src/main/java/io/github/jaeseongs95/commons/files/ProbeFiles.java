// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** What the short-lived files that ask a folder a question share: the check of the caller's name prefix, and the folder's time of last change, which such a file moves. */
final class ProbeFiles {
    private ProbeFiles() {
    }

    /** The prefix, once it is non-null, at least 3 characters and free of {@code /}, {@code \}, {@code ..} and NUL. */
    static String validatePrefix(String probeFilePrefix) {
        Objects.requireNonNull(probeFilePrefix, "probeFilePrefix");
        if (probeFilePrefix.length() < 3) {
            throw new IllegalArgumentException("probeFilePrefix must be at least 3 characters");
        }
        if (probeFilePrefix.indexOf('/') >= 0 || probeFilePrefix.indexOf('\\') >= 0 || probeFilePrefix.contains("..") || probeFilePrefix.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("probeFilePrefix must not contain '/', '\\', '..', or NUL");
        }
        return probeFilePrefix;
    }

    /** The time of the folder's last change; null when it cannot be read. */
    static @Nullable FileTime modifiedTime(Path folder) {
        try {
            return Files.getLastModifiedTime(folder);
        } catch (IOException | SecurityException unknown) {
            System.getLogger(ProbeFiles.class.getName()).log(System.Logger.Level.DEBUG, "Cannot read the modification time of a folder ({0})",
                    unknown.getClass().getSimpleName());
            return null;
        }
    }

    /** Gives a folder back the time of its last change; nothing for a time that was not read. */
    static void restoreModifiedTime(Path folder, @Nullable FileTime changed) {
        if (changed == null) {
            return;
        }
        try {
            Files.setLastModifiedTime(folder, changed);
        } catch (IOException | SecurityException notRestored) {
            System.getLogger(ProbeFiles.class.getName()).log(System.Logger.Level.WARNING, "The modification time of a folder stays moved by a probe file ({0})",
                    notRestored.getClass().getSimpleName());
        }
    }
}
