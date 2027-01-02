// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The build of a program file. */
@VeridgerKind("UNIT")
class BuildIdentityTest {

    // TODO-CASE The same program file has the same build wherever it lies and whenever it was written, also inside another jar; a file of the same size with another end is another build.
    @Test
    @DisplayName("the build is the content of the file")
    void theBuildIsTheContent(@TempDir Path directory) throws Exception {
        byte[] content = new byte[BuildIdentity.END_BYTES + 100];
        new Random(1).nextBytes(content);
        Path file = Files.write(directory.resolve("program.jar"), content);
        String build = BuildIdentity.of(file, 1);

        Files.setLastModifiedTime(file, FileTime.fromMillis(0));
        assertThat(BuildIdentity.of(file, 1)).isEqualTo(build);
        try (FileSystem jar = FileSystems.newFileSystem(directory.resolve("outer.jar"), Map.of("create", "true"))) {
            assertThat(BuildIdentity.of(Files.copy(file, jar.getPath("program.jar")), 1)).isEqualTo(build);
        }
        assertThat(BuildIdentity.of(file, 2)).isNotEqualTo(build);
        content[content.length - 1]++;
        assertThat(BuildIdentity.of(Files.write(file, content), 1)).isNotEqualTo(build);
    }

    // TODO-CASE The build is the protocol, the size and the CRC32 of the end in hexadecimal, as the stored builds are.
    @Test
    @DisplayName("the format of a build is protocol-size-checksum")
    void theFormatIsStable(@TempDir Path directory) throws IOException {
        assertThat(BuildIdentity.of(Files.writeString(directory.resolve("program.jar"), "123456789"), 1)).isEqualTo("1-9-cbf43926");
    }
}
