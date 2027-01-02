// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The end of a tree of real processes; a program starts its child when the test says so. */
@VeridgerKind("INT")
class ProcessTreeProcessTest {
    private static final Duration WAIT = Duration.ofSeconds(60);

    private static final String PROGRAM = """
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.nio.file.StandardCopyOption;

            public class Program {
                public static void main(String[] args) throws Exception {
                    if (args.length == 0) {
                        Thread.sleep(600_000);
                        return;
                    }
                    Path dir = Path.of(args[0]);
                    while (!Files.exists(dir.resolve("start"))) {
                        Thread.sleep(10);
                    }
                    Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx128m", "-cp", dir.toString(), "Program")
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    Path written = Files.writeString(dir.resolve("child.part"), Long.toString(child.pid()));
                    Files.move(written, dir.resolve("child"), StandardCopyOption.ATOMIC_MOVE);
                    while (!Files.exists(dir.resolve("end"))) {
                        Thread.sleep(10);
                    }
                }
            }
            """;

    @TempDir
    Path dir;

    private Process program() throws IOException {
        ChildPrograms.program(dir, "Program", PROGRAM);
        return new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "-cp", dir.toString(), "Program", dir.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    /** Has the program start its child, and answers the child. */
    private ProcessHandle startedChild() throws Exception {
        Files.createFile(dir.resolve("start"));
        ChildPrograms.awaitFile(dir.resolve("child"));
        return ProcessHandle.of(Long.parseLong(Files.readString(dir.resolve("child")))).orElseThrow();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0024")
    void aChildStartedAfterTheLastLookIsEnded() throws Exception {
        Process program = program();
        ProcessHandle child = null;
        try {
            ProcessTree tree = ProcessTree.of(program);
            tree.look();
            child = startedChild();

            assertEquals(List.of(), tree.end(Duration.ZERO, WAIT));

            assertFalse(ProcessTree.isLive(child));
            assertFalse(program.isAlive());
        } finally {
            end(program, child);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0025")
    void aChildOfAnEndedParentThatWasSeenIsEnded() throws Exception {
        Process program = program();
        ProcessHandle child = null;
        try {
            ProcessTree tree = ProcessTree.of(program);
            child = startedChild();
            tree.look();
            Files.createFile(dir.resolve("end"));
            assertTrue(program.waitFor(WAIT));
            assertTrue(ProcessTree.isLive(child));

            assertEquals(List.of(), tree.end(Duration.ZERO, WAIT));

            assertFalse(ProcessTree.isLive(child));
        } finally {
            end(program, child);
        }
    }

    private static void end(Process program, @Nullable ProcessHandle child) throws Exception {
        program.destroyForcibly();
        program.waitFor();
        if (child != null) {
            var exit = child.onExit();
            child.destroyForcibly();
            exit.get(WAIT.toSeconds(), TimeUnit.SECONDS);
        }
    }
}
