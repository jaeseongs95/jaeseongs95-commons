// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ScriptRunTest {

    // TODO-CASE a script gets its arguments, variables, folder and a closed input, and its exit code and output are answered
    @Test
    void aScriptIsRunAndAnswers(@TempDir Path dir) throws IOException, InterruptedException {
        Optional<Path> bash = HostShells.bash();
        assumeTrue(bash.isPresent(), "a shell");
        Path script = Files.writeString(dir.resolve("run.sh"),
                "read line || echo closed\necho \"$1 $SAMPLE\"\necho wrong >&2\n: > here\nexit 3\n");

        ScriptRun run = ScriptRun.bash(bash.orElseThrow(), script, dir, Map.of("SAMPLE", "value"), "first");

        assertThat(run.exit()).isEqualTo(3);
        assertThat(run.output()).containsExactly("closed", "first value", "wrong");
        assertThat(dir.resolve("here")).exists();
    }
}
