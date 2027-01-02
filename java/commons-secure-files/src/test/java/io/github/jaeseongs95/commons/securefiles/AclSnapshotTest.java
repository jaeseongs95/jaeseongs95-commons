// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OTHER;
import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Node;

/** What is saved of a path before a run changes it, and put back when the run fails. */
@VeridgerKind("UNIT")
class AclSnapshotTest {

    private static final AclSnapshot.Takeover NEVER = path -> {
        throw new AssertionError("no path is closed: " + path);
    };

    private static List<AclEntry> entries(UserPrincipal owner) {
        return AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true);
    }

    private static Node folder(InMemoryFileSystem files, String name) {
        Node node = files.add(files.path(name), true);
        node.owner = OWNER;
        node.acl.addAll(entries(OWNER));
        return node;
    }

    // TODO-CASE the owner and the entries are put back once, and a path that is as it was is not touched
    @Test
    void putsBackWhatWasSaved() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node node = folder(files, "C:/folder");
            Path path = files.path("C:/folder");
            AclSnapshot.Saved saved = AclSnapshot.read(path);

            AclAccess.set(path, entries(OTHER));
            AclAccess.setOwner(path, OTHER);
            AclSnapshot.putBack(List.of(saved), NEVER);
            int changes = node.aclChanges + node.ownerChanges;
            AclSnapshot.putBack(List.of(saved), NEVER);

            assertThat(node.acl).isEqualTo(entries(OWNER));
            assertThat(node.owner).isEqualTo(OWNER);
            assertThat(node.aclChanges + node.ownerChanges).isEqualTo(changes);
        }
    }

    // TODO-CASE a path that cannot be put back is named, the others are put back and a path that is gone is passed over
    @Test
    void aPathThatCannotBePutBackStopsNoOther() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node first = folder(files, "C:/first");
            Node replaced = folder(files, "C:/replaced");
            AclSnapshot.Saved gone = new AclSnapshot.Saved(files.path("C:/gone"), OWNER, entries(OWNER), false);
            List<AclSnapshot.Saved> saved = List.of(AclSnapshot.read(files.path("C:/first")), AclSnapshot.read(files.path("C:/replaced")), gone);
            AclAccess.set(files.path("C:/first"), entries(OTHER));
            replaced.other = true;

            assertThatThrownBy(() -> AclSnapshot.putBack(saved, NEVER)).isInstanceOf(IOException.class)
                    .hasMessageStartingWith("the saved access could not be put back everywhere: ").hasMessageContaining("C:/replaced")
                    .hasMessageNotContaining("C:/gone").satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
            assertThat(first.acl).isEqualTo(entries(OWNER));
        }
    }

    // TODO-CASE a closed path is taken over, and its entries close it again
    @Test
    void aClosedPathIsTakenOver() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node node = folder(files, "C:/closed");
            Path path = files.path("C:/closed");
            AclSnapshot.Saved saved = AclSnapshot.read(path);
            AclAccess.set(path, entries(OTHER));
            List<Path> taken = new ArrayList<>();
            AclSnapshot.Calls closed = new AclSnapshot.Calls() {
                @Override
                public List<AclEntry> acl(Path asked) throws IOException {
                    if (taken.isEmpty()) {
                        throw new AccessDeniedException(asked.toString());
                    }
                    return AclAccess.read(asked);
                }
            };

            AclSnapshot.putBack(List.of(saved), asked -> {
                taken.add(asked);
                return OTHER;
            }, closed);

            assertThat(taken).containsExactly(path);
            assertThat(node.acl).isEqualTo(entries(OWNER));
        }
    }

    // TODO-CASE an owner that is refused is set once the path is taken, and the entries end as they were saved
    @Test
    void anOwnerThatIsRefusedIsSetOnceThePathIsTaken() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node node = folder(files, "C:/folder");
            Path path = files.path("C:/folder");
            AclSnapshot.Saved saved = AclSnapshot.read(path);
            AclAccess.setOwner(path, OTHER);
            List<List<AclEntry>> written = new ArrayList<>();
            AclSnapshot.Calls refusing = new AclSnapshot.Calls() {
                @Override
                public void write(Path asked, List<AclEntry> acl, boolean keptOut) throws IOException {
                    written.add(acl);
                    AclAccess.set(asked, acl, keptOut);
                }

                @Override
                public void giveTo(Path asked, UserPrincipal owner) throws IOException {
                    // allowed only once the list lets the account that took the path in
                    if (node.acl.stream().noneMatch(entry -> entry.principal().equals(OTHER))) {
                        throw new AccessDeniedException(asked.toString());
                    }
                    AclAccess.setOwner(asked, owner);
                }
            };

            AclSnapshot.putBack(List.of(saved), _ -> OTHER, refusing);

            assertThat(node.owner).isEqualTo(OWNER);
            assertThat(node.acl).isEqualTo(entries(OWNER));
            assertThat(written).as("let in for the moment, then closed again").hasSize(2);
            assertThat(written.getLast()).isEqualTo(entries(OWNER));
        }
    }

    // TODO-CASE a folder of a host gets its entries and its inheritance back
    @Test
    void onAnAclHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        Path folder = Files.createDirectory(temp.resolve("folder"));
        AclSnapshot.Saved saved = AclSnapshot.read(folder);

        AclAccess.set(folder, entries(saved.owner()));
        AclSnapshot.putBack(List.of(saved), NEVER);

        assertThat(AclSnapshot.read(folder)).isEqualTo(saved);
    }
}
