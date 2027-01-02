// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Says where the private copies of driver jars are put. {@link JdbcDrivers} reads, writes and checks the bytes itself; an implementation only makes the folder and the files
 * (with an access of its own, an access list of Windows for example) and removes them.
 */
public interface DriverCopies {
    /**
     * Makes a new folder that only its owner reads; the jars of one request are copied into it.
     *
     * @return the folder
     * @throws IOException when it cannot be made
     */
    Path newFolder() throws IOException;

    /**
     * Makes a new empty file in a folder of {@link #newFolder}. The path it returns is the one the copy is written to and read from.
     *
     * @param folder a folder this made
     * @param name the file name
     * @return the file
     * @throws IOException when it cannot be made, also when the name is taken
     */
    Path newFile(Path folder, String name) throws IOException;

    /**
     * Removes a file or an emptied folder this made; nothing reads it any more. One that is gone is no failure.
     *
     * @param fileOrFolder what to remove
     * @throws IOException when it cannot be removed
     */
    void discard(Path fileOrFolder) throws IOException;

    /**
     * Copies into new folders of the temporary files that their owner alone uses, by permission bits or an access list, whichever the file system has ({@code PrivateTemp}).
     *
     * @return the copies
     */
    static DriverCopies temporaryFiles() {
        return new TemporaryDriverCopies();
    }
}
