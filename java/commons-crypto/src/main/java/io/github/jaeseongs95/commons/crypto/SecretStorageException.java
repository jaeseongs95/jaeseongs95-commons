// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;

/**
 * A folder or a file that holds a secret is not what the storage of secrets ({@link PrivateStorage}) needs: it is refused and nothing is repaired or skipped. The message is the
 * name of the {@link SecretStorageFailure} only; {@code path()} names the folder or the file, never its content.
 */
public final class SecretStorageException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why the storage path was refused. */
    private final SecretStorageFailure failure;
    /** The refused folder or file path as text. */
    private final String path;

    /**
     * Creates a refusal of {@code path}.
     *
     * @param failure the structured reason for refusal
     * @param path the refused folder or file path
     * @throws NullPointerException when {@code failure} or {@code path} is {@code null}
     */
    public SecretStorageException(SecretStorageFailure failure, Path path) {
        this(failure, path, null);
    }

    /**
     * Creates a refusal of {@code path} with the failure it answers, kept as the cause for the log.
     *
     * @param failure the structured reason for refusal
     * @param path the refused folder or file path
     * @param cause the underlying cause, or {@code null}
     * @throws NullPointerException when {@code failure} or {@code path} is {@code null}
     */
    public SecretStorageException(SecretStorageFailure failure, Path path, @Nullable Throwable cause) {
        super(Objects.requireNonNull(failure, "failure").name(), cause);
        this.failure = failure;
        this.path = Objects.requireNonNull(path, "path").toString();
    }

    /**
     * Returns why the storage path was refused.
     *
     * @return the structured {@link SecretStorageFailure}
     */
    public SecretStorageFailure failure() {
        return failure;
    }

    /**
     * Returns what is open in the refused path, where that is why it was refused.
     *
     * @return the exposures of the {@link ExposedPathException} behind this refusal, or an empty list
     */
    public List<Exposure> exposures() {
        return getCause() instanceof ExposedPathException exposed ? exposed.exposures() : List.of();
    }

    /**
     * Returns the refused folder or file path as text.
     *
     * @return the refused path text
     */
    public String path() {
        return path;
    }
}
