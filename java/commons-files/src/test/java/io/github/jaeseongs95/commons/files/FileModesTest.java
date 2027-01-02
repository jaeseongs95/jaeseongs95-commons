// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** Modes where there are permission bits, the read-only flag where there is only DOS. */
@VeridgerKind("UNIT")
class FileModesTest {
    private static final Set<String> NEITHER = Set.of("basic");

    private static Path folderIn(InMemoryFileSystem files) {
        Path folder = files.path("/folder");
        files.add(folder, true);
        return folder;
    }

    private static boolean posixHost(Path path) throws IOException {
        return FileKind.of(path).filter(FileKind.POSIX::equals).isPresent();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0240")
    void theModesHaveFixedValues() {
        assertEquals("rw-------", FileModes.PRIVATE);
        assertEquals("rwx------", FileModes.PRIVATE_DIRECTORY);
        assertEquals("r--------", FileModes.PRIVATE_READ_ONLY);
        assertEquals("rw-r-----", FileModes.GROUP_READABLE);
        assertEquals("rw-r--r--", FileModes.WORLD_READABLE);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0241")
    void creationFollowsTheVolume() throws IOException {
        try (InMemoryFileSystem linux = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(InMemoryFileSystem.POSIX);
                InMemoryFileSystem neither = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(NEITHER);
                InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(InMemoryFileSystem.ACL)) {
            FileAttribute<?>[] attributes = FileModes.creation(folderIn(linux), FileModes.PRIVATE);

            assertEquals(1, attributes.length);
            assertEquals("posix:permissions", attributes[0].name());
            assertEquals(PosixFilePermissions.fromString("rw-------"), attributes[0].value());
            assertEquals(PosixFilePermissions.fromString("rwx------"), FileModes.creation(folderIn(linux).resolve("new"), FileModes.PRIVATE_DIRECTORY)[0].value());
            assertEquals(0, FileModes.creation(folderIn(neither), FileModes.PRIVATE).length);
            assertEquals(0, FileModes.creation(folderIn(acl).resolve("x"), FileModes.PRIVATE).length);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0242")
    void applyGivesTheMode() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path file = files.path("/etc/settings");
            InMemoryFileSystem.Node node = files.add(file, false);

            FileModes.apply(file, FileModes.GROUP_READABLE);
            assertEquals("rw-r-----", PosixFilePermissions.toString(node.permissions));
            FileModes.apply(file, Set.of(PosixFilePermission.OWNER_READ));
            assertEquals("r--------", PosixFilePermissions.toString(node.permissions));
            assertEquals(2, node.permissionChanges);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0243")
    void applyOnTheHost(@TempDir Path temp) throws IOException {
        Path file = Files.createFile(temp.resolve("registration"));

        FileModes.apply(file, FileModes.GROUP_READABLE);

        if (posixHost(file)) {
            assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        } else {
            assertEquals(0, Files.size(file));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0244")
    void makeWritableAddsOnlyTheOwnersWriteBit() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path file = files.path("/shared");
            InMemoryFileSystem.Node node = files.add(file, false);
            node.permissions = PosixFilePermissions.fromString("r--r-----");

            FileModes.makeWritable(file);

            assertEquals("rw-r-----", PosixFilePermissions.toString(node.permissions));
        }
    }

    // TODO-CASE A file made private has the mode of its owner alone where there are permission bits, and loses only the read-only flag where there is DOS.
    @Test
    void makePrivateLeavesNothingToTheGroupOrOthers() throws IOException {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem dos = new InMemoryFileSystem(InMemoryFileSystem.DOS_ONLY)) {
            Path shared = posix.path("/shared");
            InMemoryFileSystem.Node node = posix.add(shared, false);
            for (String mode : new String[] {"rw-r--r--", "r--------", "rwxrwxrwx"}) {
                node.permissions = PosixFilePermissions.fromString(mode);
                FileModes.makePrivate(shared);
                assertEquals(FileModes.PRIVATE, PosixFilePermissions.toString(node.permissions), mode);
            }
            Path closed = dos.path("C:/closed");
            InMemoryFileSystem.Node closedNode = dos.add(closed, false);
            closedNode.readOnly = true;
            FileModes.makePrivate(closed);
            assertFalse(closedNode.readOnly);
            assertEquals(0, closedNode.permissionChanges);
        }
    }

    // TODO-CASE Setting and clearing the read-only flag leaves the other DOS attributes of a file as they were.
    @Test
    void theOtherDosAttributesStayAsTheyWere() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.windows().toBuilder().setAttributeViews("basic", "owner", "dos").build())) {
            Path file = Files.createFile(fs.getPath("C:\\attributed"));
            DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class);
            dos.setHidden(true);
            dos.setSystem(true);
            dos.setArchive(true);
            for (Change change : new Change[] {FileModes::makeReadOnly, FileModes::makeWritable, FileModes::makeReadOnly, FileModes::makePrivate}) {
                change.apply(file);
                assertTrue(dos.readAttributes().isHidden() && dos.readAttributes().isSystem() && dos.readAttributes().isArchive());
            }
            assertFalse(dos.readAttributes().isReadOnly());
        }
    }

    private interface Change {
        void apply(Path file) throws IOException;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0245")
    void readOnlyAndWritableByMode() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path file = files.path("/var/attachment");
            InMemoryFileSystem.Node node = files.add(file, false);

            FileModes.makeReadOnly(file);
            assertEquals(FileModes.PRIVATE_READ_ONLY, PosixFilePermissions.toString(node.permissions));
            FileModes.makeWritable(file);
            assertEquals(FileModes.PRIVATE, PosixFilePermissions.toString(node.permissions));
            assertFalse(node.readOnly);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0246")
    void readOnlyAndWritableByTheDosFlag() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.DOS_ONLY)) {
            Path file = files.path("C:/attachments/one");
            InMemoryFileSystem.Node node = files.add(file, false);

            FileModes.makeReadOnly(file);
            assertTrue(node.readOnly);
            FileModes.makeWritable(file);
            assertFalse(node.readOnly);
            assertEquals(0, node.permissionChanges);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0247")
    void readOnlyAndWritableOnTheHost(@TempDir Path temp) throws IOException {
        Path file = Files.createFile(temp.resolve("attachment"));

        FileModes.makeReadOnly(file);
        assertTrue(readOnly(file));
        FileModes.makeWritable(file);
        assertFalse(readOnly(file));
    }

    private static boolean readOnly(Path file) throws IOException {
        if (posixHost(file)) {
            return FileModes.PRIVATE_READ_ONLY.equals(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
        return (Boolean) Files.getAttribute(file, "dos:readonly");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0248")
    void aLinkIsRefused() {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem dos = new InMemoryFileSystem(InMemoryFileSystem.DOS_ONLY)) {
            Path link = posix.path("/etc/link");
            InMemoryFileSystem.Node linkNode = posix.add(link, false);
            linkNode.link = true;
            Path other = posix.path("/other");
            InMemoryFileSystem.Node otherNode = posix.add(other, true);
            otherNode.other = true;
            Path junction = dos.path("C:/junction");
            InMemoryFileSystem.Node junctionNode = dos.add(junction, true);
            junctionNode.other = true;

            for (Path refused : new Path[] {link, other}) {
                assertThrows(FileSystemException.class, () -> FileModes.apply(refused, FileModes.PRIVATE));
                assertThrows(FileSystemException.class, () -> FileModes.apply(refused, Set.of(PosixFilePermission.OWNER_READ)));
            }
            for (Path refused : new Path[] {link, other, junction}) {
                assertThrows(FileSystemException.class, () -> FileModes.makeReadOnly(refused));
                assertThrows(FileSystemException.class, () -> FileModes.makeWritable(refused));
                assertThrows(FileSystemException.class, () -> FileModes.makePrivate(refused));
            }
            assertEquals(0, linkNode.permissionChanges + otherNode.permissionChanges);
            assertFalse(junctionNode.readOnly);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0249")
    void whereTheViewIsMissingNothingIsChanged() throws IOException {
        try (InMemoryFileSystem neither = new InMemoryFileSystem(NEITHER);
                InMemoryFileSystem noDos = new InMemoryFileSystem(InMemoryFileSystem.DOS_ONLY).withoutView("dos");
                InMemoryFileSystem noPosix = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withoutView("posix")) {
            Path plain = neither.path("/plain");
            InMemoryFileSystem.Node plainNode = neither.add(plain, false);
            Path dosFile = noDos.path("C:/one");
            InMemoryFileSystem.Node dosNode = noDos.add(dosFile, false);
            Path posixFile = noPosix.path("/one");
            InMemoryFileSystem.Node posixNode = noPosix.add(posixFile, false);

            FileModes.apply(plain, FileModes.PRIVATE);
            FileModes.apply(posixFile, FileModes.PRIVATE);
            assertThrows(IOException.class, () -> FileModes.makeReadOnly(plain));
            assertThrows(IOException.class, () -> FileModes.makeReadOnly(dosFile));
            assertThrows(IOException.class, () -> FileModes.makeReadOnly(posixFile));
            for (Path refused : new Path[] {plain, dosFile, posixFile}) {
                assertThrows(IOException.class, () -> FileModes.makePrivate(refused));
            }

            assertFalse(plainNode.readOnly);
            assertEquals(0, plainNode.permissionChanges);
            assertFalse(dosNode.readOnly);
            assertEquals(0, posixNode.permissionChanges);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0629")
    void aClosedFileLosesItsWriteBitsWhereTheStoreHasPermissionsAndGetsThemBack() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build())) {
            Path file = Files.createFile(fs.getPath("/segments"));

            FileModes.makeReadOnly(file);
            assertEquals("r--------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
            FileModes.makeWritable(file);
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0630")
    void aClosedFileIsMarkedReadOnlyWhereTheStoreHasThatAttributeInstead() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.windows().toBuilder().setAttributeViews("basic", "owner", "dos").build())) {
            Path file = Files.createFile(fs.getPath("C:\\segments"));
            DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class);

            FileModes.makeReadOnly(file);
            assertTrue(dos.readAttributes().isReadOnly());
            FileModes.makeWritable(file);
            assertFalse(dos.readAttributes().isReadOnly());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0631")
    void makeReadOnlyAndMakeWritableRefuseSymbolicLinksDirectoriesAndUnsupportedStores() throws IOException {
        try (FileSystem posixFs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build())) {
            Path target = Files.createFile(posixFs.getPath("/target"));
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-r--r--"));
            Path link = Files.createSymbolicLink(posixFs.getPath("/link"), target);
            Path dir = Files.createDirectory(posixFs.getPath("/dir"));

            assertThrows(IOException.class, () -> FileModes.makeReadOnly(link));
            assertThrows(IOException.class, () -> FileModes.makeWritable(link));
            assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)), "symlink target permissions must not be changed");

            assertThrows(IOException.class, () -> FileModes.makeReadOnly(dir));
            assertThrows(IOException.class, () -> FileModes.makeWritable(dir));
        }
        try (FileSystem basicOnly = Jimfs.newFileSystem(Configuration.unix())) {
            Path file = Files.createFile(basicOnly.getPath("/plain"));
            assertThrows(IOException.class, () -> FileModes.makeReadOnly(file));
            assertThrows(IOException.class, () -> FileModes.makeWritable(file));
        }
    }
}
