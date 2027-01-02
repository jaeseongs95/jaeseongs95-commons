// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;

@VeridgerKind("UNIT")
class WindowsOwnershipTest {

    private static final Duration SECOND = Duration.ofSeconds(1);

    /** What a run ended with: the exit code of the tool, or {@code null} when it did not end in time. */
    private static ToolProcess.Result result(@Nullable Integer code, String error) {
        return new ToolProcess.Result(code == null ? OptionalInt.empty() : OptionalInt.of(code), new ToolProcess.Captured(new byte[0], false),
                new ToolProcess.Captured(error.getBytes(StandardCharsets.UTF_8), false), code == null, false, true, List.of());
    }

    private static void give(Path path, ToolRunner runner, Map<String, String> environment) throws IOException {
        WindowsOwnership.giveToAdministrators(path, runner, environment, SECOND, SECOND, SECOND);
    }

    // TODO-CASE takeown of the system folder gives the path to the administrators, without the variables that load code.
    @Test
    void takeownOfTheSystemFolderIsRun(@TempDir Path temp) throws Exception {
        List<ToolProcess.Command> run = new ArrayList<>();
        Path file = temp.resolve("file");

        give(file, command -> {
            run.add(command);
            return result(0, "");
        }, Map.of("SystemRoot", temp.toString()));

        assertThat(run).singleElement().satisfies(command -> {
            assertThat(command.command()).containsExactly(temp.resolve("System32").resolve("takeown.exe").toString(), "/f", file.toString(), "/a");
            assertThat(command.directory()).isEqualTo(temp.toAbsolutePath());
            assertThat(command.environment().inherit()).isTrue();
            assertThat(command.environment().remove().test("LD_PRELOAD")).isTrue();
        });
    }

    // TODO-CASE Without an absolute SystemRoot nothing is started.
    @Test
    void nothingIsStartedWithoutTheWindowsFolder(@TempDir Path temp) {
        for (Map<String, String> environment : List.of(Map.<String, String>of(), Map.of("SystemRoot", ""), Map.of("SystemRoot", "Windows"))) {
            assertThatThrownBy(() -> give(temp.resolve("file"), _ -> {
                throw new AssertionError("started");
            }, environment)).isInstanceOf(IOException.class).hasMessageContaining("SystemRoot");
        }
    }

    // TODO-CASE A tool that refuses is an access refusal with what it said, and one that does not end is a failure.
    @Test
    void aFailingToolIsReported(@TempDir Path temp) {
        Map<String, String> environment = Map.of("SystemRoot", temp.toString());

        assertThatThrownBy(() -> give(temp.resolve("file"), _ -> result(1, " no right \n"), environment))
                .isInstanceOf(AccessDeniedException.class).hasMessageEndingWith("no right");
        assertThatThrownBy(() -> give(temp.resolve("file"), _ -> result(null, ""), environment))
                .isInstanceOf(IOException.class).hasMessageContaining("in time");
    }

    // TODO-CASE An interrupted run is an interrupted input or output and the thread stays interrupted.
    @Test
    void anInterruptionIsKept(@TempDir Path temp) {
        boolean interrupted;
        try {
            assertThatThrownBy(() -> give(temp.resolve("file"), _ -> {
                throw new InterruptedException();
            }, Map.of("SystemRoot", temp.toString()))).isInstanceOf(InterruptedIOException.class);
        } finally {
            interrupted = Thread.interrupted();
        }
        assertThat(interrupted).isTrue();
    }
}
