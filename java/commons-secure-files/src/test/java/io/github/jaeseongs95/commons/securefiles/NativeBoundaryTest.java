// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.ChildJvm;

/** Where JNA may be used, and that a host without ACLs never loads it. */
@VeridgerKind("CLI")
class NativeBoundaryTest {

    private static final Path SOURCES = Path.of("src", "main", "java", "io", "github", "jaeseongs95", "commons", "securefiles");

    /** Uses every class of the module as a host without ACLs does. */
    public static final class Uses {

        public static void main(String[] arguments) throws IOException {
            Path folder = Path.of(arguments[0]).toRealPath();
            FileProtection protection = FileProtection.select(folder,
                    (fileSystem, _) -> AccessPolicy.ownedBy(ProcessAccount.principal(fileSystem), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING).orElseThrow();
            PrivateFolder.ensure(folder.resolve("private"), protection);
            Path file = PrivateTemp.file(folder.resolve("private"), "child-", ".tmp");
            OwnedPath.require(file);
            PinnedDirectory.fileKey(file, Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class));
            try (PinnedDirectory pinned = PinnedDirectory.open(folder)) {
                pinned.writeAtomic("written", NewFile.ownerOnly(folder), out -> out.write(1));
            }
            PinnedDirectory.discard(folder.resolve("written"));
            try (HeldFolder held = HeldFolder.open(folder.resolve("private"))) {
                held.makePrivate();
            }
        }
    }

    private static List<String> sourcesWith(String word) throws IOException {
        Pattern pattern = Pattern.compile("^(?!\\s*(?:\\*|/)).*\\b" + word, Pattern.MULTILINE);
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.list(SOURCES)) {
            for (Path file : files.toList()) {
                if (pattern.matcher(Files.readString(file)).find()) {
                    found.add(file.getFileName().toString());
                }
            }
        }
        return found;
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0009")
    void jnaStaysBehindTheBoundary() throws IOException {
        assertThat(sourcesWith("com\\.sun\\.jna")).containsExactlyInAnyOrder("WindowsAccountNames.java", "WindowsPinnedDirectory.java");
        assertThat(sourcesWith("WindowsAccountNames\\b"))
                .containsExactlyInAnyOrder("WindowsAccountNames.java", "WellKnownAccounts.java");
        assertThat(sourcesWith("WindowsPinnedDirectory\\b"))
                .containsExactlyInAnyOrder("WindowsPinnedDirectory.java", "PinnedDirectory.java", "AclAccess.java");
        assertThat(Files.readString(SOURCES.resolve("WindowsAccountNames.java"))).contains("\nfinal class WindowsAccountNames");
        assertThat(Files.readString(SOURCES.resolve("WindowsPinnedDirectory.java"))).contains("\nfinal class WindowsPinnedDirectory");
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0010")
    void aHostWithoutAclsLoadsNoJna(@TempDir Path temp) throws Exception {
        Assumptions.assumeFalse(FileSystems.getDefault().supportedFileAttributeViews().contains("acl"), "a host without ACLs");

        ChildJvm.Result result = ChildJvm.running(Uses.class).jvmOptions("-verbose:class").arguments(temp.toString()).run();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.output()).contains("securefiles.SecureDirectoryStreamPinnedDirectory").doesNotContain("com.sun.jna.");
    }
}
