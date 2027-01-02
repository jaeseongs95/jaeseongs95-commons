// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import io.github.jaeseongs95.commons.test.ChildProcesses;
import io.github.jaeseongs95.commons.test.HostShells;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;

/** The signed digest lists that the tests of the script fragments verify, each made by the test that reads it. */
final class SignedSums {
    static final String SIGNER = "test-release";
    private static final Duration LIMIT = Duration.ofSeconds(60);

    private SignedSums() {
    }

    /** A new key pair at {@code key}; answers the line of the public key. */
    static String key(Path key) throws IOException, InterruptedException {
        keygen(key.getParent(), "-q", "-t", "ed25519", "-N", "", "-C", "test", "-f", key.toString());
        return Files.readString(key.resolveSibling(key.getFileName() + ".pub")).strip();
    }

    /** Writes the signature of {@code file} to the file of the same name with {@code .sig}. */
    static void sign(Path key, Path file) throws IOException, InterruptedException {
        keygen(file.getParent(), "-q", "-Y", "sign", "-f", key.toString(), "-n", SIGNER, file.toString());
    }

    /** The SHA-256 of {@code content}, the text that the tests write into the files they download. */
    static String contentSha256() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("content".getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void keygen(Path folder, String... arguments) throws IOException, InterruptedException {
        var keygen = HostShells.onPath("ssh-keygen");
        Assumptions.assumeTrue(keygen.isPresent(), "no ssh-keygen on PATH");
        var command = new java.util.ArrayList<>(List.of(keygen.orElseThrow().toString()));
        command.addAll(List.of(arguments));
        Path output = folder.resolve("ssh-keygen.log");
        try (ChildProcesses children = new ChildProcesses(LIMIT)) {
            Process process = children.start(new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()));
            process.getOutputStream().close();
            if (!process.waitFor(LIMIT.toMillis(), TimeUnit.MILLISECONDS) || process.exitValue() != 0) {
                throw new AssertionError("ssh-keygen failed: " + Files.readString(output));
            }
        }
    }
}
