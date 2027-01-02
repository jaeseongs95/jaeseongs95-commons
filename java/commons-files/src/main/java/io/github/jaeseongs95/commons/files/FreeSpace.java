// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * The look at the free space of a volume before a copy starts, so that a copy that cannot fit is refused while everything is still as it was. The volume can fill after the
 * look: that fails as a write does.
 */
public final class FreeSpace {

    /** How many bytes are free for a writer in a folder. */
    @FunctionalInterface
    public interface Usable {
        /**
         * Returns the free bytes.
         *
         * @param folder an existing folder
         * @return the bytes that this process can write there
         * @throws IOException when the volume cannot be asked
         */
        long bytes(Path folder) throws IOException;
    }

    /** What the volume of the folder says ({@link java.nio.file.FileStore#getUsableSpace}). */
    public static final Usable OF_THE_VOLUME = folder -> Files.getFileStore(folder).getUsableSpace();

    private FreeSpace() {
    }

    /**
     * Requires {@code needed} bytes to be free in {@code folder}.
     *
     * @param folder an existing folder that will be written to
     * @param needed the bytes that will be written
     * @param usable how the free bytes are found, {@link #OF_THE_VOLUME} but in a test
     * @throws FileSystemException naming the folder, what is needed and what is free, when there is less than needed
     * @throws IOException when the volume cannot be asked
     */
    public static void require(Path folder, long needed, Usable usable) throws IOException {
        long free = Objects.requireNonNull(usable, "usable").bytes(folder);
        if (free < needed) {
            throw new FileSystemException(folder.toString(), null, "the volume has " + free + " bytes free and the copy needs " + needed);
        }
    }
}
