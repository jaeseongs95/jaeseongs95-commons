// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static java.nio.file.attribute.PosixFilePermissions.asFileAttribute;
import static java.nio.file.attribute.PosixFilePermissions.fromString;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory.NewFileMode;
import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.ChildProcesses;
import io.github.jaeseongs95.commons.test.FileSystemFeatures;

/** The modes of managed files do not depend on the umask of the process that writes them. */
@VeridgerKind("UNIT")
class ManagedFilesUmaskTest {

    @TempDir
    Path tmp;

    // TODO-CASE under a umask of 077 a written and a copied file are readable by everybody and a backup keeps the mode of its file
    @Test
    @EnabledIf(FileSystemFeatures.POSIX)
    void theUmaskTakesNothingAway() throws Exception {
        Files.writeString(tmp.resolve("source.jar"), "jar");
        Path foreign = Files.writeString(tmp.resolve("foreign.service"), "hand-written");
        Files.setPosixFilePermissions(foreign, fromString("rw-r-----"));
        Path log = tmp.resolve("probe.log");
        List<String> command = new ArrayList<>(List.of("/bin/sh", "-c", "umask 077 && exec \"$@\"", "sh"));
        command.addAll(ChildJvm.running(Probe.class).arguments(tmp.toString()).command());
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());

        try (ChildProcesses children = new ChildProcesses(Duration.ofSeconds(30))) {
            Process process = children.start(builder);
            assertThat(process.waitFor(Duration.ofMinutes(2))).as("the probe ended").isTrue();
            assertThat(process.exitValue()).as(Files.readString(log, StandardCharsets.UTF_8)).isZero();
        }

        // the control file shows that the umask was in force
        assertThat(mode(tmp.resolve("control"))).isEqualTo("rw-------");
        assertThat(mode(tmp.resolve("etc/x.service"))).isEqualTo("rw-r--r--");
        assertThat(mode(tmp.resolve("copied.jar"))).isEqualTo("rw-r--r--");
        assertThat(mode(tmp.resolve("foreign.service.backup"))).isEqualTo("rw-r-----");
    }

    private static String mode(Path file) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
    }

    /** The child that runs under the umask. */
    public static final class Probe {

        private Probe() {
        }

        public static void main(String[] args) throws IOException {
            Path work = Path.of(args[0]);
            Files.createFile(work.resolve("control"), asFileAttribute(fromString("rw-r--r--")));
            ManagedFiles files = new ManagedFiles(text -> false, ".backup", 1024);
            NewFile everybody = NewFile.of(NewFileMode.WORLD_READABLE).over(AtomicFiles.Existing.ANY_FILE);
            byte[] unit = "unit".getBytes(StandardCharsets.UTF_8);
            files.write(work.resolve("etc/x.service"), unit, everybody, ManagedFiles.Links.REFUSE, (backup, how) -> { });
            files.write(work.resolve("foreign.service"), unit, everybody, ManagedFiles.Links.REFUSE, (backup, how) -> { });
            files.copy(work.resolve("source.jar"), work.resolve("copied.jar"), everybody, ManagedFiles.Links.REFUSE);
        }
    }
}
