// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The access lists that a policy makes and its judgment of access lists and permission bits. */
@VeridgerKind("UNIT")
class AccessPolicyTest {
    private static final UserPrincipal OWNER = () -> "owner";
    private static final UserPrincipal OTHER = () -> "other";
    private static final AccessPolicy ALONE = AccessPolicy.ownedBy(OWNER);
    private static final AccessPolicy WITH_READER = new AccessPolicy(Set.of(OWNER), Set.of(OTHER), Set.of());

    private static AclEntry allow(UserPrincipal who, Set<AclEntryPermission> permissions) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions).build();
    }

    private static AclEntry fullControl(UserPrincipal who) {
        return allow(who, EnumSet.allOf(AclEntryPermission.class));
    }

    // TODO-CASE the list of an owner alone is one full-control entry, inherited in a folder and not set on a file
    @Test
    void theListOfTheOwnerAloneIsOneFullControlEntry() {
        AclEntry folder = ALONE.entries(true).getFirst();

        assertEquals(1, ALONE.entries(true).size());
        assertEquals(AclEntryType.ALLOW, folder.type());
        assertEquals(OWNER, folder.principal());
        assertEquals(EnumSet.allOf(AclEntryPermission.class), folder.permissions());
        assertEquals(Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT), folder.flags());
        assertEquals(Set.of(), ALONE.entries(false).getFirst().flags());
    }

    // TODO-CASE a reader gets the read of a folder with traversal or of a file without it, unless it is the owner
    @Test
    void aReaderGetsTheReadOfAFolderOrOfAFile() {
        List<AclEntry> folder = WITH_READER.entries(true);
        List<AclEntry> file = WITH_READER.entries(false);

        assertEquals(2, folder.size());
        assertEquals(OTHER, folder.get(1).principal());
        assertEquals(AccessPolicy.READ_FOLDER, folder.get(1).permissions());
        assertTrue(AccessPolicy.READ_FOLDER.contains(AclEntryPermission.EXECUTE));
        assertEquals(AccessPolicy.READ_FILE, file.get(1).permissions());
        assertTrue(!AccessPolicy.READ_FILE.contains(AclEntryPermission.EXECUTE));
        assertEquals(Set.of(), file.get(1).flags());
        assertEquals(ALONE.entries(true), new AccessPolicy(Set.of(OWNER), Set.of(OWNER), Set.of()).entries(true));
    }

    // TODO-CASE a reader may hold at most the read of the kind of the path, metadata rights are harmless for anybody
    @Test
    void anEntryOfAnotherAccountMayNotPassTheReadOfTheKind() {
        assertEquals(List.of(), WITH_READER.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FOLDER)), true));
        assertEquals(List.of(new Exposure.Principal("other", Set.of(AclEntryPermission.EXECUTE))),
                WITH_READER.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FOLDER)), false));
        assertEquals(List.of(), WITH_READER.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FILE)), false));
        assertEquals(List.of(), ALONE.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.HARMLESS)), false));
        assertEquals(1, WITH_READER.judge(OWNER, List.of(allow(OTHER, Set.of(AclEntryPermission.WRITE_DATA))), false).size());
        assertEquals(Set.of(AclEntryPermission.READ_ATTRIBUTES, AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE), AccessPolicy.HARMLESS);
        assertTrue(AccessPolicy.READ_FILE.contains(AclEntryPermission.READ_DATA) && AccessPolicy.READ_FILE.containsAll(AccessPolicy.HARMLESS));
    }

    // TODO-CASE the exact entry set that an installation writes (owners full control, a service reading, administrators) is accepted
    @Test
    void anInstalledEntrySetIsAccepted() {
        UserPrincipal system = () -> "system";
        AccessPolicy installed = new AccessPolicy(Set.of(OWNER), Set.of(OTHER), Set.of(system));

        assertEquals(List.of(), installed.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FILE), fullControl(system)), false));
        assertEquals(List.of(), installed.judge(OWNER, List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FOLDER), fullControl(system)), true));
        assertEquals(1, ALONE.judge(OWNER, List.of(fullControl(OWNER), fullControl(system)), false).size());
    }

    // TODO-CASE an administrator may own a path with an access list and no path with permission bits
    @Test
    void anAdministratorMayOwnAPathWithAnAccessList() {
        AccessPolicy policy = new AccessPolicy(Set.of(OWNER), Set.of(), Set.of(OTHER));

        assertEquals(List.of(), policy.judge(OTHER, List.of(fullControl(OWNER)), true));
        assertEquals(List.of(new Exposure.NotOwner("other")), policy.judge(OTHER, PosixFilePermissions.fromString("rwx------")));
        assertEquals(List.of(OWNER), policy.entries(true).stream().map(AclEntry::principal).toList());
    }

    // TODO-CASE a list without an ALLOW entry, a wrong owner and any permission bit beyond the owner are exposures
    @Test
    void anEmptyListAWrongOwnerAndGroupBitsAreExposures() {
        assertEquals(List.of(new Exposure.EmptyAcl()), ALONE.judge(OWNER, List.of(), false));
        assertEquals(List.of(new Exposure.NotOwner("other")), ALONE.judge(OTHER, List.of(fullControl(OWNER)), false));
        assertEquals(List.of(), ALONE.judge(OWNER, PosixFilePermissions.fromString("rwx------")));
        for (String mode : List.of("rw-r-----", "rw--w----", "rw---x---", "rw----r--", "rw-----w-", "rwx-----x")) {
            assertEquals(List.of(new Exposure.Mode(PosixFilePermissions.fromString(mode))), WITH_READER.judge(OWNER, PosixFilePermissions.fromString(mode)), mode);
        }
        assertEquals(List.of(new Exposure.NotOwner("owner")), new AccessPolicy(Set.of(), Set.of(), Set.of()).judge(OWNER, Set.of()));
        assertThrows(IllegalStateException.class, () -> new AccessPolicy(Set.of(), Set.of(), Set.of()).entries(false));
    }

    // TODO-CASE an exposure says what is open in one set of words
    @Test
    void anExposureDescribesWhatIsOpen() {
        assertEquals("an ACL without an entry", new Exposure.EmptyAcl().describe());
        assertEquals("rw-r-----", new Exposure.Mode(PosixFilePermissions.fromString("rw-r-----")).describe());
        assertEquals("an ACL that allows other", new Exposure.Principal("other", Set.of()).describe());
    }
}
