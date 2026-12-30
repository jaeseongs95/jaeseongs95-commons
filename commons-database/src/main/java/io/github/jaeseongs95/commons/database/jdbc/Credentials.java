// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.crypto.SecretStorageFailure;
import io.github.jaeseongs95.commons.crypto.SecretStorageException;
import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * Reads a password from the file a config points at: the first line, trimmed, without the byte order mark a Windows editor or PowerShell puts first in a UTF-8 file. The file is read
 * through the port of the storage of secrets ({@link PrivateStorage}), which refuses
 * what is not a regular file and an empty file; what is done about the access of the file is the implementation's own. The value is a {@link SecretValue}, so it is never logged
 * or put in a URL.
 */
public final class Credentials {
    /** The character a UTF-8 file starts with when its writer marks it (EF BB BF): a mark of the file, never a character of the password. */
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private Credentials() {
    }

    /**
     * Reads the trimmed first line of a UTF-8 credential file through {@code storages}.
     *
     * @param file the path to the password file
     * @param storages the secret storage port
     * @return the password wrapped in a {@link SecretValue}
     * @throws DatabaseException {@link DatabaseFailure#DB_CREDENTIAL_UNREADABLE} if the file cannot be read, is empty, or is not valid UTF-8
     */
    public static SecretValue read(Path file, PrivateStorage storages) {
        char[] text;
        try {
            // The value read from the file is an intermediate: the characters are taken from it, and it is destroyed at once.
            SecretValue stored = storages.readSecret(file);
            try {
                text = utf8(stored);
            } finally {
                stored.destroy();
            }
        } catch (IOException cause) {
            throw new DatabaseException(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, "A database credential file cannot be read.", cause);
        } catch (SecretStorageException refusal) {
            if (refusal.failure() != SecretStorageFailure.PRIVATE_STORAGE_EMPTY) {
                throw refusal; // a path that is not a regular file is the port's refusal, named by its own code
            }
            throw new DatabaseException(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, "A database credential file is empty.", refusal);
        }
        try {
            int end = 0;
            while (end < text.length && text[end] != '\n') {
                end++;
            }
            int from = text.length > 0 && text[0] == BYTE_ORDER_MARK ? 1 : 0;
            while (from < end && text[from] <= ' ') {
                from++;
            }
            int to = end;
            while (to > from && text[to - 1] <= ' ') {
                to--;
            }
            if (from == to) {
                throw new DatabaseException(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, "A database credential file is empty.");
            }
            for (int at = from; at < to; at++) {
                if (text[at] == '\0') {
                    throw notUtf8(null); // the text of a UTF-16 file read as UTF-8 has a NUL character between its characters
                }
            }
            return SecretValue.of(CharBuffer.wrap(text, from, to - from));
        } finally {
            SecretValue.clear(text);
        }
    }

    /** The characters of the file; the caller clears them. A byte that is no UTF-8 is refused, not replaced: a password with another character in it is only a login that fails. */
    private static char[] utf8(SecretValue stored) {
        byte[] bytes = stored.revealBytes();
        char[] decoded = new char[bytes.length]; // UTF-8 never has fewer bytes than its text has UTF-16 units
        try {
            CharBuffer out = CharBuffer.wrap(decoded);
            CoderResult result = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes), out, true);
            if (result.isError()) {
                result.throwException();
            }
            return Arrays.copyOf(decoded, out.position());
        } catch (CharacterCodingException unreadable) {
            throw notUtf8(unreadable);
        } finally {
            SecretValue.clear(bytes);
            SecretValue.clear(decoded);
        }
    }

    private static DatabaseException notUtf8(@Nullable CharacterCodingException cause) {
        return new DatabaseException(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, "A database credential file is not UTF-8 text (a file saved as UTF-16 by a Windows tool?): save the password as UTF-8.", cause);
    }
}
