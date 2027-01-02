// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;
import java.util.Set;

/** One way in which a path is open to more than its {@link AccessPolicy} allows. */
public sealed interface Exposure {

    /**
     * Returns what is open, in the words of a failure message.
     *
     * @return the text
     */
    default String describe() {
        return switch (this) {
            case NotOwner(String owner) -> "an owner that is not allowed: " + owner;
            case EmptyAcl() -> "an ACL without an entry";
            case Mode(Set<PosixFilePermission> mode) -> PosixFilePermissions.toString(mode);
            case Principal(String name, Set<AclEntryPermission> _) -> "an ACL that allows " + name;
            case Unprotectable() -> "a file store with neither permission bits nor access lists";
            case WrongKind(boolean directory) -> directory ? "a file where a folder is expected" : "a folder where a file is expected";
        };
    }

    /**
     * The path is owned by an account that the policy does not name as owner.
     *
     * @param owner the name of the account that owns it
     */
    record NotOwner(String owner) implements Exposure {
        /** Requires the name. */
        public NotOwner {
            Objects.requireNonNull(owner, "owner");
        }
    }

    /** The access list has no ALLOW entry. */
    record EmptyAcl() implements Exposure {
    }

    /**
     * The permission bits give the group or others access.
     *
     * @param mode all permission bits of the path
     */
    record Mode(Set<PosixFilePermission> mode) implements Exposure {
        /** Copies the bits. */
        public Mode {
            mode = Set.copyOf(mode);
        }
    }

    /**
     * An ALLOW entry gives an account more than the policy allows.
     *
     * @param name the name of the account
     * @param permissions the rights beyond what the policy allows that account
     */
    record Principal(String name, Set<AclEntryPermission> permissions) implements Exposure {
        /** Copies the rights. */
        public Principal {
            Objects.requireNonNull(name, "name");
            permissions = Set.copyOf(permissions);
        }
    }

    /** The file store says nothing about who may use a path. */
    record Unprotectable() implements Exposure {
    }

    /**
     * The path is not of the kind that the caller asked about.
     *
     * @param directoryExpected whether a folder was asked about; a file otherwise
     */
    record WrongKind(boolean directoryExpected) implements Exposure {
    }
}
