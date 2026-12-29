// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import io.github.jaeseongs95.commons.base.SafeFailure;
import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;

/**
 * A sealer with a local key file: AES-256-GCM with a random 96-bit IV per value, the additional data binding a
 * value to its name and to the caller's data, the 256-bit data key a file the caller names.
 * It keeps a database dump or a copied state file on its own from revealing a value;
 * a program running as the same OS user can read the key file too and is not stopped by this.
 *
 * <p>Stored form: {@code v1.<iv>.<ciphertext and tag>}, base64url.
 *
 * <p>The additional data is the prefix given to the constructor, a NUL, the form tag, a NUL, the name and then every entry of the caller's data. The prefix is therefore part of
 * every sealed value: <strong>a value sealed under one prefix does not open under another</strong>, so a product must keep passing the same prefix for as long as it has sealed values. */
@Slf4j
public final class LocalFileSealer implements SecretSealer {
    /** The stored forms of a sealed value: the first part of its text says which one it is. */
    private enum Format {
        V1;

        private final String tag = name().toLowerCase(Locale.ROOT);

        /** Whether the text is this form's tag. */
        boolean isTaggedAs(String text) {
            return tag.equals(text);
        }
    }

    /** The form written now. */
    private static final Format FORMAT = Format.V1;
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final Pattern PARTS = Pattern.compile("\\.");

    /** The two codes a failure of this sealer carries; {@code SecretSealException} is the sealer API's type, which takes its code as text. */
    private enum Refusal {
        SECRET_KEY_UNAVAILABLE, SECRET_UNREADABLE;

        SecretSealException failure() {
            return new SecretSealException(name());
        }

        SecretSealException failure(Throwable cause) {
            return new SecretSealException(name(), cause);
        }
    }

    private final Path keyFile;
    private final SecureRandom random;
    private final PrivateStorage storages;
    private final String aadPrefix;

    /**
     * @param random the process's {@link SecureRandom}, which makes every IV and the key
     * @param storages creates the key file owner-only and reads it: the port of the storage of secrets, which refuses a key file that is not a regular file or is empty
     * @param aadPrefix the first part of the additional data of every value; there is no default. Changing it makes every value sealed before unreadable
     */
    public LocalFileSealer(Path keyFile, SecureRandom random, PrivateStorage storages, String aadPrefix) {
        this.keyFile = keyFile;
        this.random = random;
        this.storages = storages;
        this.aadPrefix = Objects.requireNonNull(aadPrefix, "aadPrefix");
    }

    @Override
    public SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] key = key(true);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(additionalData(name, aad));
            byte[] sealed = cipher.doFinal(plaintext);
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return new SealedValue(FORMAT.tag + "." + encoder.encodeToString(iv) + "." + encoder.encodeToString(sealed));
        } catch (GeneralSecurityException cause) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure(cause);
        } finally {
            SecretValue.clear(key);
        }
    }

    @Override
    public byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad) {
        String[] parts = PARTS.split(sealed.text(), -1);
        if (parts.length != 3 || !FORMAT.isTaggedAs(parts[0])) {
            throw Refusal.SECRET_UNREADABLE.failure();
        }
        byte[] key = key(false);
        try {
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] iv = decoder.decode(parts[1]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(additionalData(name, aad));
            return cipher.doFinal(decoder.decode(parts[2]));
        } catch (GeneralSecurityException | IllegalArgumentException cause) {
            throw Refusal.SECRET_UNREADABLE.failure(cause);
        } finally {
            SecretValue.clear(key);
        }
    }

    /** name, then every entry of the data in key order, each separated by a NUL so one field cannot run into the next. */
    private byte[] additionalData(SecretName name, Map<String, String> aad) {
        StringBuilder text = new StringBuilder(aadPrefix).append('\u0000').append(FORMAT.tag).append('\u0000').append(name.value());
        for (Map.Entry<String, String> entry : new TreeMap<>(aad).entrySet()) {
            text.append('\u0000').append(entry.getKey()).append('\u0000').append(entry.getValue());
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The data key. Created on first seal: a draft file private from its creation, then the bytes, then {@link AtomicFiles#createNew} gives it the key's name only when no file has it,
     * so a reader never sees a partial file and, when two processes race, exactly one key wins (the loser reads the winner's). One key wins on every
     * operating system, and on a file system without hard links too.
     */
    private byte[] key(boolean create) {
        byte[] existing = readKey();
        if (existing != null) {
            return existing;
        }
        if (!create) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure();
        }
        try {
            Path folder = keyFile.toAbsolutePath().getParent();
            storages.createFolder(folder);
            storages.requireSafeFolder(folder);
            Path temporary = storages.createDraft(keyFile);
            try {
                writeFreshKey(temporary);
                if (!AtomicFiles.createNew(temporary, keyFile)) {
                    // Another process created it between our read and now; the key below is read from the winner's file.
                    LOG.debug("The key file was created by another process first; its key is used.");
                }
            } finally {
                discard(temporary);
            }
        } catch (IOException cause) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure(cause);
        }
        byte[] created = readKey();
        if (created == null) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure();
        }
        return created;
    }

    private void writeFreshKey(Path draft) throws IOException {
        byte[] fresh = new byte[KEY_BYTES];
        random.nextBytes(fresh);
        try {
            Files.write(draft, fresh, StandardOpenOption.WRITE);
        } finally {
            SecretValue.clear(fresh);
        }
    }

    /** A leftover draft holds a key nobody uses, and no call reads it: that it stays is only reported. */
    private static void discard(Path draft) {
        try {
            Files.deleteIfExists(draft);
        } catch (IOException notRemoved) {
            LOG.warn("The temporary key file could not be removed.", SafeFailure.capture(notRemoved));
        }
    }

    private byte @Nullable [] readKey() {
        if (!Files.exists(keyFile, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        try {
            // The key file is read only through the port of the storage of secrets (a file that is not a regular file is a SecretStorageException, not caught here).
            SecretValue key = storages.readSecret(keyFile);
            try {
                if (key.length() != KEY_BYTES) {
                    throw Refusal.SECRET_KEY_UNAVAILABLE.failure();
                }
                return key.revealBytes();
            } finally {
                key.destroy(); // the value read from the file is an intermediate; the caller clears the copy it is given
            }
        } catch (IOException cause) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure(cause);
        } catch (SecretStorageException refusal) {
            if (refusal.failure() != SecretStorageFailure.PRIVATE_STORAGE_EMPTY) {
                throw refusal; // a path that is not a regular file is the port's refusal, named by its own code
            }
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure(refusal);
        }
    }
}
