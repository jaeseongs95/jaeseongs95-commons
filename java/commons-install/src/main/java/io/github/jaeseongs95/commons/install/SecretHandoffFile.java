// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

import io.github.jaeseongs95.commons.files.FolderRemoval;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.PrivateTemp;

/**
 * Hands a secret to a command through a file, for a command that takes it from its standard input and whose input is a file that the caller opens: the file and its folder are
 * the caller's alone, and the file is overwritten and removed with the folder when the command is done, however it ends.
 */
public final class SecretHandoffFile {

    /**
     * What uses the file.
     *
     * @param <T> what it is given
     */
    @FunctionalInterface
    public interface IoAction<T> {
        /**
         * Uses it.
         *
         * @param value the value
         * @throws IOException when that fails
         * @throws InterruptedException when the thread is interrupted
         */
        void run(T value) throws IOException, InterruptedException;
    }

    private SecretHandoffFile() {
    }

    /**
     * Runs {@code action} with a file that holds {@code secret} as one line of UTF-8.
     *
     * @param parent an existing plain folder, in which a private folder is made for the file
     * @param prefix the start of the name of that folder
     * @param secret the secret, which stays as it is: the caller clears it
     * @param action what uses the file
     * @throws IOException when the secret holds a line break or half a surrogate pair, the file cannot be written or removed, or the action fails
     * @throws InterruptedException when the action is interrupted
     */
    public static void use(Path parent, String prefix, char[] secret, IoAction<Path> action) throws IOException, InterruptedException {
        Objects.requireNonNull(action, "action");
        byte[] line = line(secret);
        try {
            Path folder = PrivateTemp.directory(parent, Objects.requireNonNull(prefix, "prefix"));
            // resources, so that each of the two removals is always tried and a failure of it is added to the one of the action
            try (Closeable _ = () -> FolderRemoval.remove(folder)) {
                Path file = PrivateTemp.file(folder, "secret-", ".tmp");
                try (Closeable _ = () -> overwrite(file, line.length)) {
                    write(file, line);
                    action.run(file);
                }
            }
        } finally {
            Arrays.fill(line, (byte) 0);
        }
    }

    private static byte[] line(char[] secret) throws IOException {
        for (char c : secret) {
            if (c == '\r' || c == '\n') {
                throw new IOException("The secret holds a line break");
            }
        }
        ByteBuffer encoded;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(secret));
        } catch (CharacterCodingException invalid) {
            throw new IOException("The secret cannot be encoded as UTF-8", invalid);
        }
        byte[] line = new byte[encoded.remaining() + 1];
        encoded.get(line, 0, line.length - 1);
        line[line.length - 1] = '\n';
        Arrays.fill(encoded.array(), (byte) 0);
        return line;
    }

    private static void write(Path file, byte[] content) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.wrap(content);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    /** Writes zeros over the secret, not through a link or a junction that has taken the place of a folder above the file since. */
    private static void overwrite(Path file, int length) throws IOException {
        PathGuards.requireNoLinkAncestors(file);
        Optional<BasicFileAttributes> attributes = PathGuards.readPlainIfPresent(file);
        if (attributes.isEmpty() || !attributes.orElseThrow().isRegularFile()) {
            return;
        }
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer zeros = ByteBuffer.allocate(length);
            while (zeros.hasRemaining()) {
                channel.write(zeros);
            }
            channel.force(true);
        }
    }
}
