// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * The {@link PathProtection} of a host: {@link Restricted} keeps a path to the accounts of a policy and, unlike what the JDK
 * alone can do, keeps the entries of the folders above out of it; {@link Unprotected} is the choice of a caller for a volume that
 * can hold no protection.
 */
public sealed interface FileProtection extends PathProtection {

    /** The policy of the caller, asked only for a volume that can be protected. */
    @FunctionalInterface
    interface PolicyChoice {

        /**
         * Returns who may use the paths.
         *
         * @param fileSystem where the accounts are looked up
         * @param kind       how the volume protects a path
         * @return the policy
         * @throws IOException when an account cannot be found
         */
        AccessPolicy on(FileSystem fileSystem, FileKind kind) throws IOException;
    }

    /**
     * Chooses the protection of the volume of {@code path} by what it offers, never by the name of the operating system.
     *
     * @param path the path, which need not be there yet
     * @param policy who may use it
     * @param administratorEntries what becomes of the entries of the administrators when an access list is written
     * @return the protection, or empty when the volume has neither permission bits nor access lists
     * @throws IOException when the volume cannot be found or the policy cannot be made
     */
    static Optional<FileProtection> select(Path path, PolicyChoice policy, OwnerOnly.AdministratorEntries administratorEntries) throws IOException {
        Objects.requireNonNull(administratorEntries, "administratorEntries");
        Optional<FileKind> kind = FileKind.of(path);
        if (kind.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Restricted(policy.on(path.getFileSystem(), kind.get()), administratorEntries));
    }

    /**
     * A path that only the accounts of {@code policy} can use. What it creates, how it judges and repairs is {@link OwnerOnly};
     * a folder whose access list it writes takes nothing from the folders above ({@link AclAccess#keepingOutInherited}).
     *
     * @param policy who may use the paths
     * @param administratorEntries what becomes of the entries of the administrators when an access list is written
     */
    record Restricted(AccessPolicy policy, OwnerOnly.AdministratorEntries administratorEntries) implements FileProtection {

        /**
         * Checks the choices.
         *
         * @throws NullPointerException when {@code policy} or {@code administratorEntries} is {@code null}
         */
        public Restricted {
            Objects.requireNonNull(policy, "policy");
            Objects.requireNonNull(administratorEntries, "administratorEntries");
        }

        private OwnerOnly delegate() {
            return new OwnerOnly(policy, AclAccess.keepingOutInherited(), administratorEntries);
        }

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
            return delegate().creation(path, directory);
        }

        @Override
        public List<Exposure> inspect(Path path, boolean directory) throws IOException {
            return delegate().inspect(path, directory);
        }

        @Override
        public Settlement repair(Path path, boolean directory) throws IOException {
            return delegate().repair(path, directory);
        }

        @Override
        public Settlement enforce(Path path, boolean directory) throws IOException {
            return delegate().enforce(path, directory);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            return delegate().settleNew(justMade);
        }

        @Override
        public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
            return delegate().settleNewKeepingOwner(justMade);
        }
    }

    /** No protection: nothing is given at creation and no access is judged. A link and a path of the other kind are refused all the same. */
    record Unprotected() implements FileProtection {

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) {
            return new FileAttribute<?>[0];
        }

        @Override
        public List<Exposure> inspect(Path path, boolean directory) throws IOException {
            return PathGuards.requireNotLink(path).isDirectory() == directory ? List.of() : List.of(new Exposure.WrongKind(directory));
        }

        @Override
        public Settlement repair(Path path, boolean directory) throws IOException {
            List<Exposure> found = inspect(path, directory);
            if (!found.isEmpty()) {
                throw new ExposedPathException(path, found);
            }
            return new Settlement(found, false);
        }

        @Override
        public Settlement enforce(Path path, boolean directory) throws IOException {
            return repair(path, directory);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            PathGuards.requireNotLink(justMade);
            return new Settlement(List.of(), false);
        }

        @Override
        public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
            return settleNew(justMade);
        }
    }
}
