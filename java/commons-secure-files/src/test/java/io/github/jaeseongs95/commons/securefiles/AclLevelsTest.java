// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT;
import static java.nio.file.attribute.AclEntryFlag.FILE_INHERIT;
import static java.nio.file.attribute.AclEntryFlag.INHERIT_ONLY;
import static java.nio.file.attribute.AclEntryPermission.EXECUTE;
import static java.nio.file.attribute.AclEntryPermission.READ_ACL;
import static java.nio.file.attribute.AclEntryPermission.READ_ATTRIBUTES;
import static java.nio.file.attribute.AclEntryPermission.READ_DATA;
import static java.nio.file.attribute.AclEntryPermission.READ_NAMED_ATTRS;
import static java.nio.file.attribute.AclEntryPermission.SYNCHRONIZE;
import static java.nio.file.attribute.AclEntryPermission.WRITE_ACL;
import static java.nio.file.attribute.AclEntryPermission.WRITE_OWNER;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;

/** The entries of each level, as fixed values: an installed host holds exactly these. */
@VeridgerKind("UNIT")
class AclLevelsTest {

    private static final Account SERVICE = new Account("service");
    private static final Set<AclEntryPermission> FILE = EnumSet.of(READ_DATA, READ_NAMED_ATTRS, READ_ATTRIBUTES, READ_ACL, SYNCHRONIZE);
    private static final Set<AclEntryPermission> FOLDER = EnumSet.of(READ_DATA, READ_NAMED_ATTRS, READ_ATTRIBUTES, READ_ACL, SYNCHRONIZE, EXECUTE);
    private static final Set<AclEntryFlag> BOTH = EnumSet.of(FILE_INHERIT, DIRECTORY_INHERIT);

    private static AclEntry entry(Set<AclEntryPermission> permissions, Set<AclEntryFlag> flags) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(SERVICE).setPermissions(permissions).setFlags(flags).build();
    }

    private static List<AclEntry> of(AclLevels.Level level, boolean directory, boolean granted) {
        return AclLevels.entries(SERVICE, level, directory, granted);
    }

    // TODO-CASE each level gives a folder, what is below it and a file exactly its entries
    @Test
    void eachLevelHasItsEntries() {
        assertThat(of(AclLevels.Level.TRAVERSE, true, true)).containsExactly(entry(FOLDER, Set.of()));
        assertThat(of(AclLevels.Level.TRAVERSE, true, false)).isEmpty();
        assertThat(of(AclLevels.Level.TRAVERSE, false, true)).isEmpty();
        assertThat(of(AclLevels.Level.READ, true, true)).containsExactly(entry(FOLDER, Set.of(DIRECTORY_INHERIT)),
                entry(FILE, Set.of(FILE_INHERIT, INHERIT_ONLY)));
        assertThat(of(AclLevels.Level.READ, false, true)).containsExactly(entry(FILE, Set.of()));
        assertThat(of(AclLevels.Level.SECRET, true, true)).containsExactly(entry(FOLDER, BOTH));
        assertThat(of(AclLevels.Level.SECRET, false, false)).containsExactly(entry(FILE, Set.of()));
        assertThat(of(AclLevels.Level.READ_EXECUTE, true, true)).containsExactly(entry(FOLDER, BOTH));
        assertThat(of(AclLevels.Level.READ_EXECUTE, false, true)).containsExactly(entry(FOLDER, Set.of()));
        Set<AclEntryPermission> modify = EnumSet.allOf(AclEntryPermission.class);
        modify.remove(WRITE_ACL);
        modify.remove(WRITE_OWNER);
        assertThat(of(AclLevels.Level.MODIFY, true, false)).containsExactly(entry(modify, BOTH));
        assertThat(of(AclLevels.Level.MODIFY, false, true)).containsExactly(entry(modify, Set.of()));
    }

    // TODO-CASE a read is added only where the list does not give it, and nothing else of the list changes
    @Test
    void aReadIsAddedOnce() {
        AclEntry other = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(new Account("owner"))
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();

        List<AclEntry> given = AclLevels.withRead(List.of(other), SERVICE, true);

        assertThat(given).containsExactly(other, entry(FOLDER, BOTH));
        assertThat(AclLevels.withRead(given, SERVICE, true)).isSameAs(given);
        List<AclEntry> notInherited = List.of(entry(FOLDER, Set.of()));
        assertThat(AclLevels.withRead(notInherited, SERVICE, true)).containsExactly(entry(FOLDER, Set.of()), entry(FOLDER, BOTH));
        assertThat(AclLevels.withRead(notInherited, SERVICE, false)).isSameAs(notInherited);
    }
}
