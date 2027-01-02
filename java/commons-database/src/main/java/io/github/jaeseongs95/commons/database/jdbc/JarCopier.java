// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Makes the private copy of a driver jar that is read instead of the user's file, so that what was checked is what runs. An implementation that sets the access of the copy in
 * a way of its own (an access list of Windows) is given to {@link JdbcDrivers}.
 */
public interface JarCopier {
    /**
     * Copies {@code source} to a new file that only its owner reads, from one open channel. The copy keeps the file name of the source.
     *
     * @param source the jar to copy
     * @return the copy
     * @throws IOException when the source cannot be read, is not a regular file or changed while it was read, or the copy cannot be written
     */
    Path copy(Path source) throws IOException;

    /**
     * Removes a copy this copier made; nothing reads it any more.
     *
     * @param copy the copy
     * @throws IOException when it cannot be removed
     */
    void discard(Path copy) throws IOException;

    /**
     * Copies into a new folder of the temporary files for each jar. On a file system with POSIX permissions the JDK makes that folder for its owner alone.
     *
     * @return the copier
     */
    static JarCopier temporaryFiles() {
        return new TemporaryJarCopier();
    }
}
