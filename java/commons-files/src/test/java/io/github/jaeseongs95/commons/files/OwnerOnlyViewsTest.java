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
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** {@link OwnerOnly} on file systems in memory: what looking leaves alone, what repairing and settling change. */
@VeridgerKind("UNIT")
class OwnerOnlyViewsTest {
    private static final InMemoryFileSystem.Account OWNER = new InMemoryFileSystem.Account("owner");
    private static final InMemoryFileSystem.Account OTHER = new InMemoryFileSystem.Account("other");
    private static final AccessPolicy ALONE = AccessPolicy.ownedBy(OWNER);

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

    // TODO-CASE looking at a file that a service may read changes neither its access list nor its owner
    @Test
    void lookingAtAFileAReaderMayReadLeavesItsListAsItIs() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            List<AclEntry> installed = List.of(fullControl(OWNER), allow(OTHER, AccessPolicy.READ_FILE));
            InMemoryFileSystem.Node node = node(files, "/file", false, installed.toArray(AclEntry[]::new));
            OwnerOnly protection = new OwnerOnly(new AccessPolicy(Set.of(OWNER), Set.of(OTHER), Set.of()));

            assertEquals(List.of(), protection.inspect(files.path("/file")));
            assertTrue(protection.repair(files.path("/file")).removed().isEmpty());

            assertEquals(installed, node.acl);
            assertEquals(0, node.aclChanges + node.ownerChanges);
        }
    }

    // TODO-CASE a repair returns what it removed, keeps the administrators' entries and says that the JDK blocks no inheritance
    @Test
    void aRepairTellsWhatItRemovedAndKeepsTheAdministrators() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            InMemoryFileSystem.Account system = new InMemoryFileSystem.Account("system");
            InMemoryFileSystem.Node node = node(files, "/file", false, fullControl(OWNER), fullControl(OTHER), fullControl(system));
            AccessPolicy policy = new AccessPolicy(Set.of(OWNER), Set.of(), Set.of(system));

            PathProtection.Settlement repaired = new OwnerOnly(policy).repair(files.path("/file"));

            assertEquals(List.of(new Exposure.Principal("other", EnumSet.allOf(AclEntryPermission.class))), repaired.removed());
            assertFalse(repaired.inheritanceBlocked());
            assertEquals(List.of(policy.entries(false).getFirst(), fullControl(system)), node.acl);
        }
    }

    // TODO-CASE settling a new path takes the ownership and writes the policy list, and what stays exposed is thrown
    @Test
    void settlingANewPathTakesTheOwnershipAndRefusesWhatStaysOpen() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger")) {
            InMemoryFileSystem.Node node = node(files, "/folder", true, fullControl(OTHER));
            node.owner = OTHER;

            new OwnerOnly(ALONE).settleNew(files.path("/folder"));

            assertEquals(OWNER, node.owner);
            assertEquals(ALONE.entries(true), node.acl);
            node(leaky, "/x", false, fullControl(OWNER));
            ExposedPathException stays = assertThrows(ExposedPathException.class, () -> new OwnerOnly(ALONE).settleNew(leaky.path("/x")));
            assertTrue(stays.getMessage().contains("stranger"));
        }
    }

    // TODO-CASE a writer that blocks inheritance is used for every settled and repaired path and reported as blocking
    @Test
    void aWriterThatBlocksInheritanceWritesEvenAListThatIsRight() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            node(files, "/file", false, fullControl(OWNER));
            int[] writes = {0};
            OwnerOnly protection = new OwnerOnly(ALONE, new OwnerOnly.AclWriter() {
                @Override
                public void write(Path path, List<AclEntry> entries) {
                    writes[0]++;
                }

                @Override
                public boolean blocksInheritance() {
                    return true;
                }
            });

            assertTrue(protection.settleNew(files.path("/file")).inheritanceBlocked());
            assertTrue(protection.repair(files.path("/file")).inheritanceBlocked());
            assertEquals(2, writes[0]);
        }
    }

    // TODO-CASE the creation attributes follow the volume: a mode for a folder and a file, or the access list of the policy
    @Test
    void creationGivesAModeOrTheListOfThePolicy() throws IOException {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            posix.add(posix.path("/folder"), true);
            acl.add(acl.path("/folder"), true);
            OwnerOnly protection = new OwnerOnly(ALONE);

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

    // TODO-CASE looking, repairing and settling refuse a reparse point and change nothing, and a listed view that is not handed out is an IOException
    @Test
    void aReparsePointIsRefusedAndNothingIsChanged() throws IOException {
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem noView = new InMemoryFileSystem(InMemoryFileSystem.ACL).withoutView("acl")) {
            InMemoryFileSystem.Node junction = node(acl, "C:/junction", true);
            junction.other = true;
            node(noView, "C:/plain", true);
            OwnerOnly protection = new OwnerOnly(ALONE);

            assertThrows(PathGuards.LinkException.class, () -> protection.inspect(acl.path("C:/junction")));
            assertThrows(PathGuards.LinkException.class, () -> protection.repair(acl.path("C:/junction")));
            assertThrows(PathGuards.LinkException.class, () -> protection.settleNew(acl.path("C:/junction")));
            assertEquals(0, junction.aclChanges + junction.ownerChanges);
            FileSystemException missing = assertThrows(FileSystemException.class, () -> protection.inspect(noView.path("C:/plain")));
            assertTrue(missing.getMessage().contains("no ACLs"));
        }
    }

    // TODO-CASE a volume without permission bits and access lists is reported by a look and refused at creation, whatever its file system lists
    @Test
    void aVolumeWithNeitherIsRefused() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic", "dos"))) {
            files.add(files.path("/fat32"), true);
            OwnerOnly protection = new OwnerOnly(ALONE);

            assertEquals(List.of(new Exposure.Unprotectable()), protection.inspect(files.path("/fat32")));
            assertThrows(ExposedPathException.class, () -> protection.creation(files.path("/fat32/secrets"), true));
            assertThrows(ExposedPathException.class, () -> protection.repair(files.path("/fat32")));
        }
    }
}
