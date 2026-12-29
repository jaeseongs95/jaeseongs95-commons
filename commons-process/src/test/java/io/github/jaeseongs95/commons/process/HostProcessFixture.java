// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.test.ChildJvm;

/** A real process to watch: this class's main runs in its own JVM and sleeps until killed. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class HostProcessFixture {
    /** The argument that makes this main a parent: it starts a sleeper of its own, prints its id and start, and stays alive, so the sleeper is no child of the test's JVM. */
    static final String PARENT = "parent";

    static void main(String[] args) throws Exception {
        if (args.length > 0 && PARENT.equals(args[0])) {
            Process sleeper = command().start();
            // the id and the start of the sleeper as this JVM reads them: the start a watcher that ran before a restart has stored
            String line = sleeper.pid() + " " + sleeper.toHandle().info().startInstant().map(Object::toString).orElse("") + "\n";
            // The line is the protocol with the test, so it goes to the process's output itself, held open until this JVM collects the sleeper.
            try (FileOutputStream out = new FileOutputStream(FileDescriptor.out)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
                out.flush();
                // this JVM collects the sleeper when it ends, as a host's own parent does
                sleeper.waitFor();
            }
        }
        Thread.sleep(10 * 60_000L);
    }

    static Process start() throws IOException {
        return command().start();
    }

    /** A JVM that runs this main as a parent (its output is the sleeper's id and start, one line). */
    static Process startParent() throws IOException {
        List<String> argv = new ArrayList<>(command().command());
        argv.add(PARENT);
        return new ProcessBuilder(argv).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    private static ProcessBuilder command() {
        return new ProcessBuilder(ChildJvm.running(HostProcessFixture.class, "commons.test").command()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
    }
}
