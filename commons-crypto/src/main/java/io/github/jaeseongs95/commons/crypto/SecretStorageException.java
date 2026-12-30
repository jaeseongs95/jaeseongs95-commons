// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.Serial;
import java.nio.file.Path;
import java.util.Objects;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * A folder or a file that holds a secret is not what the storage of secrets ({@link PrivateStorage}) needs: it is refused and nothing is repaired or skipped. The message is the
 * name of the {@link SecretStorageFailure} only; {@code path()} names the folder or the file, never its content.
 */
public final class SecretStorageException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why it was refused. */
    @Getter
    private final SecretStorageFailure failure;
    /** The folder or file that was refused, as text. */
    @Getter
    private final String path;

    /**
     * Creates a refusal of {@code path}.
     *
     * @param failure the structured reason for refusal
     * @param path the refused folder or file path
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
     */
    public SecretStorageException(SecretStorageFailure failure, Path path, @Nullable Throwable cause) {
        super(Objects.requireNonNull(failure, "failure").name(), cause);
        this.failure = failure;
        this.path = path.toString();
    }
}
