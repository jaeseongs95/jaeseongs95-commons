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
     * @return the protection, or empty when the volume has neither permission bits nor access lists
     * @throws IOException when the volume cannot be found or the policy cannot be made
     */
    static Optional<FileProtection> select(Path path, PolicyChoice policy) throws IOException {
        Optional<FileKind> kind = FileKind.of(path);
        if (kind.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Restricted(policy.on(path.getFileSystem(), kind.get())));
    }

    /**
     * A path that only the accounts of {@code policy} can use. What it creates, how it judges and repairs is {@link OwnerOnly};
     * an access list that it writes takes nothing from the folders above ({@link AclAccess#keepingOutInherited}).
     *
     * @param policy who may use the paths
     */
    record Restricted(AccessPolicy policy) implements FileProtection {

        /**
         * Checks the policy.
         *
         * @throws NullPointerException when {@code policy} is {@code null}
         */
        public Restricted {
            Objects.requireNonNull(policy, "policy");
        }

        private OwnerOnly delegate() {
            return new OwnerOnly(policy, AclAccess.keepingOutInherited());
        }

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
            return delegate().creation(path, directory);
        }

        @Override
        public List<Exposure> inspect(Path path) throws IOException {
            return delegate().inspect(path);
        }

        @Override
        public Settlement repair(Path path) throws IOException {
            return delegate().repair(path);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            return delegate().settleNew(justMade);
        }
    }

    /** No protection: nothing is given at creation and nothing is judged. A link is refused all the same. */
    record Unprotected() implements FileProtection {

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) {
            return new FileAttribute<?>[0];
        }

        @Override
        public List<Exposure> inspect(Path path) throws IOException {
            PathGuards.requireNotLink(path);
            return List.of();
        }

        @Override
        public Settlement repair(Path path) throws IOException {
            return new Settlement(inspect(path), false);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            return repair(justMade);
        }
    }
}
