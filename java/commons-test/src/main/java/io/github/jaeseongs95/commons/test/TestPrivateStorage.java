// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.crypto.SecretStorageException;
import io.github.jaeseongs95.commons.crypto.SecretStorageFailure;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * The stand-in of the port {@link PrivateStorage} for the tests of code that takes the port and has no real storage of secrets. It keeps what every implementation keeps of the
 * contract, with the same reasons: a path that is not a regular file where a secret file is read, or not a folder where a folder is required, is PRIVATE_STORAGE_NOT_PLAIN; an
 * empty secret file is PRIVATE_STORAGE_EMPTY; a file that exists is never created again; the bytes read are copied into the value and the copy this class made is overwritten.
 * What it does not do is a real implementation's own: it gives what it creates the default access of the file system (the access that a real implementation gives is tested where
 * that implementation is). It records the calls it takes, so that a test can show that a folder or a file was made by the port.
 */
public final class TestPrivateStorage implements PrivateStorage {
    private final List<String> calls = new CopyOnWriteArrayList<>();

    /** Creates an empty call-recording stand-in storage. */
    public TestPrivateStorage() {
    }

    /**
     * The calls taken so far, in order, as {@code createFolder <path>}, {@code createFile <path>}, {@code createDraft <path>}, {@code requireSafeFolder <path>}, {@code readSecret <path>},
     * {@code writeSecret <path>}.
     *
     * @return immutable snapshot of recorded calls in invocation order
     */
    public List<String> calls() {
        return List.copyOf(calls);
    }

    @Override
    public void createFolder(Path folder) throws IOException {
        calls.add("createFolder " + folder);
        Files.createDirectories(folder);
    }

    @Override
    public void createFile(Path file) throws IOException {
        calls.add("createFile " + file);
        Files.createFile(file);
    }

    @Override
    public Path createDraft(Path target) throws IOException {
        calls.add("createDraft " + target);
        return AtomicFiles.createDraft(target);
    }

    @Override
    public void requireSafeFolder(Path folder) throws IOException {
        calls.add("requireSafeFolder " + folder);
        requireFolder(folder);
    }

    @Override
    public SecretValue readSecret(Path file) throws IOException {
        calls.add("readSecret " + file);
        if (!Files.readAttributes(file, BasicFileAttributes.class).isRegularFile()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
        }
        byte[] bytes = Files.readAllBytes(file);
        try {
            if (bytes.length == 0) {
                throw refusal(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, file);
            }
            return SecretValue.ofBytes(bytes);
        } finally {
            SecretValue.clear(bytes);
        }
    }

    @Override
    public void writeSecret(Path file, byte[] content, AtomicFiles.Existing existing) throws IOException {
        calls.add("writeSecret " + file);
        if (content.length == 0) {
            throw new IllegalArgumentException("A secret has at least one byte");
        }
        // The entry itself is looked at: a link, also one that leads nowhere, is not a plain file.
        if (existing == AtomicFiles.Existing.PLAIN_FILE
                && PathGuards.attributesIfPresent(file, LinkOption.NOFOLLOW_LINKS).filter(there -> !there.isRegularFile()).isPresent()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, file);
        }
        Path draft = AtomicFiles.createDraft(file);
        try {
            Files.write(draft, content);
            if (existing != AtomicFiles.Existing.NOTHING) {
                AtomicFiles.replace(draft, file);
            } else if (!AtomicFiles.createNew(draft, file)) {
                throw new FileAlreadyExistsException(file.toString());
            }
        } finally {
            Files.deleteIfExists(draft);
        }
    }

    private static void requireFolder(Path folder) throws IOException {
        if (!Files.readAttributes(folder, BasicFileAttributes.class).isDirectory()) {
            throw refusal(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, folder);
        }
    }

    private static SecretStorageException refusal(SecretStorageFailure reason, Path path) {
        return new SecretStorageException(reason, path);
    }
}
