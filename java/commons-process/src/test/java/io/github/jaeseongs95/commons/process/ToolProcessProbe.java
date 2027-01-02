// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.test.ChildJvm;

/** A process for {@link ToolProcessTest}: one {@code mode} argument picks what it does, so the tests need no shell and no OS tool. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ToolProcessProbe {
    static void main(String[] args) throws IOException, InterruptedException {
        try (FileOutputStream out = new FileOutputStream(FileDescriptor.out); FileOutputStream err = new FileOutputStream(FileDescriptor.err)) {
            run(args, out, err);
        }
    }

    private static void run(String[] args, FileOutputStream out, FileOutputStream err) throws IOException, InterruptedException {
        switch (args[0]) {
            case "say" -> {
                out.write("out-text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
                err.write("err-text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                err.flush();
                System.exit(Integer.parseInt(args[1]));
            }
            case "sleep" -> {
                writePid(args[1]);
                Thread.sleep(120_000);
            }
            case "tree" -> {
                // A child that starts a grandchild, as a launcher starts a server: both must die with the deadline.
                new ProcessBuilder(ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments("sleep", args[2]).command()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                writePid(args[1]);
                Thread.sleep(120_000);
            }
            case "flood" -> {
                byte[] chunk = new byte[64 * 1024];
                Arrays.fill(chunk, (byte) 'x');
                long remaining = Long.parseLong(args[1]);
                while (remaining > 0) {
                    int size = (int) Math.min(chunk.length, remaining);
                    out.write(chunk, 0, size);
                    remaining -= size;
                }
                out.flush();
            }
            case "flood-forever" -> {
                writePid(args[1]);
                byte[] chunk = new byte[64 * 1024];
                Arrays.fill(chunk, (byte) 'x');
                for (int round = 0; round < 100_000; round++) {
                    out.write(chunk);
                    out.flush();
                    Thread.sleep(2);
                }
            }
            case "env" -> {
                String value = System.getenv(args[1]);
                out.write((value == null ? "<unset>" : value).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            case "echo-input" -> {
                out.write(System.in.readAllBytes());
                out.flush();
            }
            case "list" -> {
                try (var entries = Files.list(Path.of(args[1]))) {
                    out.write(String.join("\n", entries.map(entry -> entry.getFileName().toString()).sorted().toList()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                out.flush();
            }
            case "cwd" -> {
                out.write(System.getProperty("user.dir").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            case "leave" -> {
                // A child that leaves a sleeper holding its pipes and ends.
                Process sleeper = new ProcessBuilder(ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments("sleep", args[1] + ".self").command()).inheritIO().start();
                Files.writeString(Path.of(args[1]), Long.toString(sleeper.pid()));
                out.write("started".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            case "fail" -> {
                // Ends without reading its input.
                err.write("boom".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                err.flush();
                System.exit(3);
            }
            case "guard" -> {
                // Runs a child that ends the tree of its parent, which is this process; it must still be here afterwards.
                Process inner = new ProcessBuilder(ChildJvm.running(ToolProcessProbe.class, "commons.test").arguments("end-parent").command()).redirectErrorStream(true).start();
                out.write(inner.getInputStream().readAllBytes());
                inner.waitFor();
                out.write(" alive".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            case "end-parent" -> {
                ProcessHandle parent = ProcessHandle.current().parent().orElseThrow();
                var survivors = ProcessTree.aliveWithId(parent.pid()).orElseThrow().end(java.time.Duration.ZERO, java.time.Duration.ofSeconds(10));
                out.write(("kept=" + survivors.contains(parent)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            }
            default -> throw new IllegalArgumentException("mode " + args[0]);
        }
    }

    private static void writePid(String file) throws IOException {
        Files.writeString(Path.of(file), Long.toString(ProcessHandle.current().pid()));
    }
}
