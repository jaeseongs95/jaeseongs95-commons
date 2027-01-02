// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** {@link OwnerOnly} on file systems in memory: what looking leaves alone, what repairing and settling change. */
@VeridgerKind("UNIT")
class OwnerOnlyViewsTest {
    private static final InMemoryFileSystem.Account OWNER = new InMemoryFileSystem.Account("owner");
    private static final InMemoryFileSystem.Account OTHER = new InMemoryFileSystem.Account("other");
    private static final AccessPolicy ALONE = AccessPolicy.ownedBy(OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS);

    private static AclEntry allow(InMemoryFileSystem.Account who, Set<AclEntryPermission> permissions) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions).build();
    }

    private static AclEntry fullControl(InMemoryFileSystem.Account who) {
        return allow(who, EnumSet.allOf(AclEntryPermission.class));
    }

    private static InMemoryFileSystem.Node node(InMemoryFileSystem files, String name, boolean directory, AclEntry... acl) {
        InMemoryFileSystem.Node node = files.add(files.path(name), directory);
        node.owner = OWNER;
        node.acl.addAll(List.of(acl));
        return node;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0280")
    void lookingAtAFileAReaderMayReadLeavesItsListAsItIs() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            List<AclEntry> installed = List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FILE));
            InMemoryFileSystem.Node node = node(files, "/file", false, installed.toArray(AclEntry[]::new));
            OwnerOnly protection = new OwnerOnly(new AccessPolicy(Set.of(OWNER), Set.of(OTHER), Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertEquals(List.of(), protection.inspect(files.path("/file"), false));
            assertTrue(protection.repair(files.path("/file"), false).removed().isEmpty());

            assertEquals(installed, node.acl);
            assertEquals(0, node.aclChanges + node.ownerChanges);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0281")
    void aRepairTellsWhatItRemovedAndKeepsTheAdministrators() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            InMemoryFileSystem.Account system = new InMemoryFileSystem.Account("system");
            InMemoryFileSystem.Node node = node(files, "/file", false, fullControl(OWNER), fullControl(OTHER), fullControl(system));
            AccessPolicy policy = new AccessPolicy(Set.of(OWNER), Set.of(), Set.of(system), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);

            PathProtection.Settlement repaired = new OwnerOnly(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING).repair(files.path("/file"), false);

            assertEquals(List.of(new Exposure.Principal("other", EnumSet.allOf(AclEntryPermission.class))), repaired.removed());
            assertFalse(repaired.inheritanceBlocked());
            assertEquals(List.of(policy.entries(false).getFirst(), fullControl(system)), node.acl);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0282")
    void settlingANewPathTakesTheOwnershipAndRefusesWhatStaysOpen() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger")) {
            InMemoryFileSystem.Node node = node(files, "/folder", true, fullControl(OTHER));
            node.owner = OTHER;

            new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING).settleNew(files.path("/folder"));

            assertEquals(OWNER, node.owner);
            assertEquals(ALONE.entries(true), node.acl);
            node(leaky, "/x", false, fullControl(OWNER));
            ExposedPathException stays = assertThrows(ExposedPathException.class, () -> new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING).settleNew(leaky.path("/x")));
            assertTrue(stays.getMessage().contains("stranger"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0283")
    void aWriterThatBlocksInheritanceWritesOnlyWhatIsOpenAndBlocksForAFolderAlone() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            node(files, "/file", false, fullControl(OWNER));
            node(files, "/open-file", false, fullControl(OWNER), fullControl(OTHER));
            node(files, "/open-folder", true, fullControl(OWNER), fullControl(OTHER));
            List<Path> written = new ArrayList<>();
            OwnerOnly protection = new OwnerOnly(ALONE, new OwnerOnly.AclWriter() {
                @Override
                public void write(Path path, List<AclEntry> entries) throws IOException {
                    written.add(path);
                    path.getFileSystem().provider().getFileAttributeView(path, AclFileAttributeView.class).setAcl(entries);
                }

                @Override
                public boolean blocksInheritance() {
                    return true;
                }
            }, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertFalse(protection.settleNew(files.path("/file")).inheritanceBlocked());
            assertFalse(protection.repair(files.path("/file"), false).inheritanceBlocked());
            assertEquals(List.of(), written);
            assertFalse(protection.settleNew(files.path("/open-file")).inheritanceBlocked());
            assertTrue(protection.repair(files.path("/open-folder"), true).inheritanceBlocked());
            assertEquals(List.of(files.path("/open-file"), files.path("/open-folder")), written);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0284")
    void creationGivesAModeOrTheListOfThePolicy() throws IOException {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            posix.add(posix.path("/folder"), true);
            acl.add(acl.path("/folder"), true);
            OwnerOnly protection = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            FileAttribute<?> folder = protection.creation(posix.path("/folder"), true)[0];
            assertEquals("posix:permissions", folder.name());
            assertEquals(PosixFilePermissions.fromString("rwx------"), folder.value());
            assertEquals(PosixFilePermissions.fromString("rw-------"), protection.creation(posix.path("/folder"), false)[0].value());
            FileAttribute<?> list = protection.creation(acl.path("/folder"), true)[0];
            assertEquals("acl:acl", list.name());
            assertEquals(ALONE.entries(true), list.value());
            assertEquals(ALONE.entries(false), protection.creation(acl.path("/folder"), false)[0].value());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0285")
    void aReparsePointIsRefusedAndNothingIsChanged() throws IOException {
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem noView = new InMemoryFileSystem(InMemoryFileSystem.ACL).withoutView("acl");
                InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            InMemoryFileSystem.Node mounted = node(posix, "/junction", true);
            mounted.other = true;
            InMemoryFileSystem.Node junction = node(acl, "C:/junction", true);
            junction.other = true;
            node(noView, "C:/plain", true);
            OwnerOnly protection = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertThrows(PathGuards.LinkException.class, () -> protection.inspect(acl.path("C:/junction"), true));
            assertThrows(PathGuards.LinkException.class, () -> protection.repair(acl.path("C:/junction"), true));
            assertThrows(PathGuards.LinkException.class, () -> protection.settleNew(acl.path("C:/junction")));
            assertEquals(0, junction.aclChanges + junction.ownerChanges);
            assertThrows(PathGuards.LinkException.class, () -> protection.inspect(posix.path("/junction"), true));
            assertThrows(PathGuards.LinkException.class, () -> protection.repair(posix.path("/junction"), true));
            assertThrows(PathGuards.LinkException.class, () -> protection.settleNew(posix.path("/junction")));
            assertEquals(0, mounted.permissionChanges + mounted.ownerChanges);
            FileSystemException missing = assertThrows(FileSystemException.class, () -> protection.inspect(noView.path("C:/plain"), true));
            assertTrue(missing.getMessage().contains("no ACLs"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0286")
    void aVolumeWithNeitherIsRefused() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic", "dos"))) {
            files.add(files.path("/fat32"), true);
            OwnerOnly protection = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertEquals(List.of(new Exposure.Unprotectable()), protection.inspect(files.path("/fat32"), true));
            assertThrows(ExposedPathException.class, () -> protection.creation(files.path("/fat32/secrets"), true));
            assertThrows(ExposedPathException.class, () -> protection.repair(files.path("/fat32"), true));
        }
    }

    // TODO-CASE A folder asked about where a file is, and a file where a folder is, is refused and left unchanged.
    @Test
    void aPathOfTheOtherKindIsRefusedAndNotChanged() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            InMemoryFileSystem.Node file = node(files, "/file", false, fullControl(OWNER), fullControl(OTHER));
            InMemoryFileSystem.Node folder = node(files, "/folder", true, fullControl(OWNER), fullControl(OTHER));
            OwnerOnly protection = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertEquals(List.of(new Exposure.WrongKind(true)), protection.inspect(files.path("/file"), true));
            assertEquals(List.of(new Exposure.WrongKind(false)), protection.inspect(files.path("/folder"), false));
            ExposedPathException refused = assertThrows(ExposedPathException.class, () -> protection.repair(files.path("/file"), true));
            assertEquals(List.of(new Exposure.WrongKind(true)), refused.exposures());
            assertThrows(ExposedPathException.class, () -> protection.enforce(files.path("/folder"), false));
            assertEquals(0, file.aclChanges + file.ownerChanges + folder.aclChanges + folder.ownerChanges);
        }
    }

    // TODO-CASE With any owner accepted, a path of another account is judged and repaired by its access alone.
    @Test
    void anyOwnerIsAcceptedWhereTheCallerChoseSo() throws IOException {
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            InMemoryFileSystem.Node listed = node(acl, "/file", false, fullControl(OWNER));
            listed.owner = OTHER;
            InMemoryFileSystem.Node moded = posix.add(posix.path("/file"), false);
            moded.owner = OTHER;
            moded.permissions = PosixFilePermissions.fromString("rw-------");
            OwnerOnly any = new OwnerOnly(AccessPolicy.ownedBy(OWNER, AccessPolicy.OwnerCheck.ANY), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
            OwnerOnly owners = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            for (Path path : List.of(acl.path("/file"), posix.path("/file"))) {
                assertEquals(List.of(), any.inspect(path, false));
                assertTrue(any.repair(path, false).removed().isEmpty());
                assertEquals(List.of(new Exposure.NotOwner("other")), owners.inspect(path, false));
            }
            assertEquals(0, listed.aclChanges + listed.ownerChanges + moded.permissionChanges);
        }
    }

    // TODO-CASE Settling a new path while keeping its owner leaves an administrator as owner and refuses a stranger without writing.
    @Test
    void settlingWhileKeepingTheOwnerLeavesAnAdministrator() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            InMemoryFileSystem.Account system = new InMemoryFileSystem.Account("system");
            InMemoryFileSystem.Node kept = node(files, "/kept", false, fullControl(OWNER), fullControl(OTHER));
            kept.owner = system;
            InMemoryFileSystem.Node foreign = node(files, "/foreign", false, fullControl(OWNER));
            foreign.owner = OTHER;
            OwnerOnly protection = new OwnerOnly(new AccessPolicy(Set.of(OWNER), Set.of(), Set.of(system), AccessPolicy.OwnerCheck.ONE_OF_OWNERS),
                    OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            protection.settleNewKeepingOwner(files.path("/kept"));
            ExposedPathException refused = assertThrows(ExposedPathException.class, () -> protection.settleNewKeepingOwner(files.path("/foreign")));

            assertEquals(system, kept.owner);
            assertEquals(ALONE.entries(false), kept.acl);
            assertEquals(List.of(new Exposure.NotOwner("other")), refused.exposures());
            assertEquals(OTHER, foreign.owner);
            assertEquals(0, foreign.aclChanges + foreign.ownerChanges);
        }
    }

    // TODO-CASE Replacing the administrator entries writes a path that only they hold rights on, and keeping them leaves it alone.
    @Test
    void theEntriesOfTheAdministratorsStayOrGoAsTheCallerChose() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            InMemoryFileSystem.Account system = new InMemoryFileSystem.Account("system");
            InMemoryFileSystem.Node kept = node(files, "/kept", false, fullControl(OWNER), fullControl(system));
            InMemoryFileSystem.Node replaced = node(files, "/replaced", false, fullControl(OWNER), fullControl(system));
            AccessPolicy policy = new AccessPolicy(Set.of(OWNER), Set.of(), Set.of(system), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);

            new OwnerOnly(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING).settleNew(files.path("/kept"));
            new OwnerOnly(policy, OwnerOnly.AdministratorEntries.REPLACE_WITH_POLICY).settleNew(files.path("/replaced"));

            assertEquals(List.of(fullControl(OWNER), fullControl(system)), kept.acl);
            assertEquals(0, kept.aclChanges);
            assertEquals(policy.entries(false), replaced.acl);
        }
    }

    // TODO-CASE Enforcing writes the list of the policy also where nothing is open, which repairing leaves alone.
    @Test
    void enforcingWritesTheListEvenWhereNothingIsOpen() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            List<AclEntry> installed = List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.HARMLESS));
            InMemoryFileSystem.Node folder = node(files, "/folder", true, installed.toArray(AclEntry[]::new));
            OwnerOnly protection = new OwnerOnly(ALONE, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            protection.repair(files.path("/folder"), true);
            assertEquals(installed, folder.acl);
            protection.enforce(files.path("/folder"), true);

            assertEquals(ALONE.entries(true), folder.acl);
        }
    }
}
