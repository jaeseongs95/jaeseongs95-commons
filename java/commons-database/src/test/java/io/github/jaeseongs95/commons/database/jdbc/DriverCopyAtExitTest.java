// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ChildJvm;

/** A closed driver leaves nothing for the end of the process to do: a copy is removed when it is closed, and its path is not on the list of files deleted at exit. */
@VeridgerKind("SEC")
class DriverCopyAtExitTest {
    // TODO-CASE 닫은 드라이버의 사본 경로가 JVM 종료 때 지울 목록에 남지 않음
    @Test
    void theEndOfTheProcessDeletesNothingWhereAClosedCopyWas(@TempDir Path folder) throws IOException, InterruptedException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Path temporary = Files.createDirectory(folder.resolve("temporary"));
        Path note = folder.resolve("copy.txt");

        ChildJvm.Result ran = ChildJvm.running(DriverCopyAtExitProgram.class)
                .argumentFileIn(folder)
                .jvmOptions("-Djava.io.tmpdir=" + temporary)
                .arguments(jar.toString(), note.toString())
                .run();

        assertEquals(0, ran.exitCode(), ran.output());
        Path copy = Path.of(Files.readString(note));
        assertTrue(copy.startsWith(temporary), copy.toString());
        assertTrue(Files.exists(copy), "the file put where the copy was outlives the process");
    }
}
