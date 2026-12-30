// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import io.github.jaeseongs95.commons.process.ToolProcess;

public final class Main {
    public static void main(String[] args) throws IOException, InterruptedException {
        String java = ProcessHandle.current().info().command().orElseThrow();
        var request = ToolProcess.Request.of(List.of(java, "-cp", System.getProperty("java.class.path"), "e2e.Child"),
                ToolProcess.Stderr.DISCARD, Duration.ofMinutes(2));
        ToolProcess.Outcome outcome = ToolProcess.run(request, Path.of("").toAbsolutePath(), "e2e", Duration.ofSeconds(10));
        if (outcome instanceof ToolProcess.Finished(int exitCode, byte[] output)) {
            System.out.println("e2e.child.exit=" + exitCode);
            System.out.println("e2e.child.output=" + new String(output, StandardCharsets.UTF_8));
        } else {
            System.out.println("e2e.child.outcome=" + outcome);
        }
    }
}
