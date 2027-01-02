// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;

import io.github.jaeseongs95.commons.process.ToolProcess;

/** Folders that hold a program of a scheduler in name only, and the answers a run of it gives. */
final class FakeSchedulers {

    static final UserAutostart.Limits LIMITS = new UserAutostart.Limits(Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(5), 64 * 1024);

    private FakeSchedulers() {
    }

    /** An executable file of that name in {@code folder}. */
    static Path program(Path folder, String name) {
        try {
            Path program = Files.writeString(folder.resolve(name), "");
            if (!program.toFile().setExecutable(true)) {
                throw new IllegalStateException("cannot make executable: " + program);
            }
            return program;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static ToolProcess.Result ended(int exitCode, String output, boolean cut) {
        return new ToolProcess.Result(OptionalInt.of(exitCode), new ToolProcess.Captured(output.getBytes(StandardCharsets.UTF_8), cut),
                new ToolProcess.Captured(new byte[0], false), false, false, true, List.of());
    }

    static ToolProcess.Result ended(int exitCode) {
        return ended(exitCode, "", false);
    }

    static ToolProcess.Result timedOut() {
        return new ToolProcess.Result(OptionalInt.empty(), new ToolProcess.Captured(new byte[0], false),
                new ToolProcess.Captured(new byte[0], false), true, false, true, List.of());
    }
}
