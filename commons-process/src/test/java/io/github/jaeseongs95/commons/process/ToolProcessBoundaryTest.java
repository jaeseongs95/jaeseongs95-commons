// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.ChildJvm;

class ToolProcessBoundaryTest {
    private static final Duration LONG = Duration.ofMinutes(2);

    @TempDir
    Path temporary;

    private Path scratchHome;

    @BeforeEach
    void prepareScratchHome() throws IOException {
        scratchHome = ScratchHomes.ownerOnly(temporary);
    }

    /** Child entry point that closes stdout and removes its redirected output file to exercise post-launch I/O failure. */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class OutputRemover {
        static void main(String[] args) throws IOException {
            try (FileOutputStream out = new FileOutputStream(FileDescriptor.out)) {
                out.flush();
            }
            Path root = Path.of(args[0]);
            try (Stream<Path> dirs = Files.list(root)) {
                for (Path dir : dirs.toList()) {
                    if (Files.isDirectory(dir) && dir.getFileName().toString().startsWith(ScratchHomes.PREFIX + "-")) {
                        try (Stream<Path> files = Files.list(dir)) {
                            for (Path file : files.toList()) {
                                if (file.getFileName().toString().endsWith(".out")) {
                                    Files.deleteIfExists(file);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void postLaunchOutputRemovalThrowsRunFailureWithStartedTrue() {
        ToolProcess.Request request = ToolProcess.Request.of(
                ChildJvm.running(OutputRemover.class, "commons.test").arguments(scratchHome.toString()).command(),
                ToolProcess.Stderr.DISCARD, LONG);
        ToolProcess.RunFailure failure = assertThrows(ToolProcess.RunFailure.class,
                () -> ToolProcess.run(request, scratchHome, ScratchHomes.PREFIX, Duration.ofSeconds(10)));
        assertTrue(failure.started(), "process had already started when output disappeared");
        assertEquals("Tool I/O failed after launch", failure.getMessage());
    }
}
