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
 * file. A call on a path that is there says whether a folder or a file is meant, and a path of the other kind is refused ({@link Exposure.WrongKind}). Every method refuses a symbolic link, a junction or another reparse point ({@link PathGuards.LinkException}) and never follows it.
 */
public interface PathProtection {

    /**
     * What a repair or a settlement did.
     *
     * @param removed what was open before and is closed now
     * @param inheritanceBlocked whether this call made certain that rights of a folder above can no longer come to the path; {@code false} where an access list was left that a
     *     folder above may hand entries to again (a file, a writer that cannot stop it) or where nothing was written
     */
    record Settlement(List<Exposure> removed, boolean inheritanceBlocked) {
        /** Copies the list. */
        public Settlement {
            removed = List.copyOf(Objects.requireNonNull(removed, "removed"));
        }
    }

    /** Chooses a protection, for {@link #lazy}. */
    @FunctionalInterface
    interface Choice {

        /**
         * Chooses.
         *
         * @return the protection
         * @throws IOException when it cannot be chosen
         */
        PathProtection choose() throws IOException;
    }

    /**
     * A protection that is chosen at the first call of one of its methods, so that a program that makes and looks at nothing pays for no choice (which may look at the volume and the
     * account). A choice that fails is not remembered: the next call chooses again. Safe to share among threads: they all use the one protection that a choice gave, and no choice
     * is made while another is under way.
     *
     * @param choice what chooses
     * @return the protection
     */
    static PathProtection lazy(Choice choice) {
        return new LazyPathProtection(choice);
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
     * @param directory whether it is meant to be a folder; a file otherwise
     * @return the exposures; empty when the path is as it must be
     * @throws java.nio.file.NoSuchFileException when there is nothing at the path
     * @throws IOException when the path is a link or its access cannot be read
     */
    List<Exposure> inspect(Path path, boolean directory) throws IOException;

    /**
     * Closes what is open of {@code path}; a path with nothing open is left as it is. A path of an owner that is not allowed, or of the other kind, is not changed.
     *
     * @param path the folder or file to fix
     * @param directory whether it is meant to be a folder; a file otherwise
     * @return what was removed
     * @throws ExposedPathException when something stays open (or nothing may be changed)
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement repair(Path path, boolean directory) throws IOException;

    /**
     * As {@link #repair}, and where the path has an access list, writes the list of the protection in its place even when nothing is open, so that entries that show no content are
     * taken away too and, where the implementation can, a folder stops taking entries from above. For a folder that the program owns as a whole.
     *
     * @param path the folder or file to fix
     * @param directory whether it is meant to be a folder; a file otherwise
     * @return what was removed
     * @throws ExposedPathException when something stays open (or nothing may be changed)
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement enforce(Path path, boolean directory) throws IOException;

    /**
     * Makes certain the protection of a folder or file that the caller has just made and that holds nothing yet: its owner, which is taken when it is none of the protection's
     * owners, and its access. A path with nothing open is not written.
     *
     * @param justMade the new folder or file
     * @return what was removed
     * @throws ExposedPathException when something stays open
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement settleNew(Path justMade) throws IOException;

    /**
     * As {@link #settleNew}, but the owner is left as the file system gave it, also where that is an administrator.
     *
     * @param justMade the new folder or file
     * @return what was removed
     * @throws ExposedPathException when something stays open, or the owner is one the protection does not accept
     * @throws IOException when the path is a link or its access cannot be read or written
     */
    Settlement settleNewKeepingOwner(Path justMade) throws IOException;
}
