// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.Objects;

/**
 * How folders and files are kept from accounts that must not use them. Looking ({@link #inspect}) and fixing ({@link #repair}) are separate calls: looking changes nothing and makes no
 * file. Every method refuses a symbolic link, a junction or another reparse point ({@link PathGuards.LinkException}) and never follows it.
 */
public interface PathProtection {

    /**
     * What a repair or a settlement did.
     *
     * @param removed what was open before and is closed now
     * @param inheritanceBlocked whether rights of a folder above can no longer come to the path; {@code false} where an access list was left that a folder above may hand entries to
     *     again (the JDK alone cannot stop that)
     */
    record Settlement(List<Exposure> removed, boolean inheritanceBlocked) {
        /** Copies the list. */
        public Settlement {
            removed = List.copyOf(Objects.requireNonNull(removed, "removed"));
        }
    }

    /**
     * Returns the attributes with which a folder or file is created private from its first instant.
     *
     * @param path the path to be made, or the folder it is made in: its volume decides the kind
     * @param directory whether a folder is made
     * @return the attributes to pass to the creating call
     * @throws ExposedPathException when the volume has neither permission bits nor access lists
     * @throws IOException when the volume cannot be found
     */
    FileAttribute<?>[] creation(Path path, boolean directory) throws IOException;

    /**
     * Returns what of {@code path} is open to more than allowed. Nothing is changed or made.
     *
     * @param path the folder or file to look at
     * @return the exposures; empty when the path is as it must be
     * @throws java.nio.file.NoSuchFileException when there is nothing at the path
     * @throws IOException when the path is a link or its access cannot be read
     */
    List<Exposure> inspect(Path path) throws IOException;

    /**
     * Closes what is open of {@code path}. The path of an owner that is not allowed is not changed.
     *
     * @param path the folder or file to fix
     * @return what was removed
     * @throws ExposedPathException when something stays open (or nothing may be changed)
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement repair(Path path) throws IOException;

    /**
     * Makes certain the protection of a folder or file that the caller has just made and that holds nothing yet: its owner, its access and, where the implementation can, that nothing
     * is inherited.
     *
     * @param justMade the new folder or file
     * @return what was removed
     * @throws ExposedPathException when something stays open
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement settleNew(Path justMade) throws IOException;
}
