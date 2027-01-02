// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import io.github.jaeseongs95.commons.process.ToolProcess;

public final class Main {
    public static void main(String[] args) throws IOException, InterruptedException {
        String java = ProcessHandle.current().info().command().orElseThrow();
        var command = ToolProcess.Command.of(List.of(java, "-cp", System.getProperty("java.class.path"), "e2e.Child"), Duration.ofMinutes(2), Duration.ZERO, Duration.ofSeconds(10))
                .withOutput(ToolProcess.Capture.bytes(64 * 1024, ToolProcess.Overflow.FAIL), ToolProcess.Capture.discard());
        ToolProcess.Result result = ToolProcess.run(command);
        if (result.exitCode().isPresent()) {
            System.out.println("e2e.child.exit=" + result.exitCode().getAsInt());
            System.out.println("e2e.child.output=" + new String(result.stdout().bytes(), StandardCharsets.UTF_8));
        } else {
            System.out.println("e2e.child.outcome=" + result);
        }
    }
}
