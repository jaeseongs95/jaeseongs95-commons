// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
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
 * every sealed value: <strong>a value sealed under one prefix does not open under another</strong>, so a product must keep passing the same prefix for as long as it has sealed values.
 */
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
    /** Base64url length without padding of a 12-byte (96-bit) IV. */
    private static final int ENCODED_IV_LENGTH = 16;
    private static final int TAG_BITS = 128;
    private static final Pattern PARTS = Pattern.compile("\\.");

    private final Path keyFile;
    private final SecureRandom random;
    private final PrivateStorage storages;
    private final String aadPrefix;

    /**
     * Creates a sealer backed by a local 256-bit key file managed through {@code storages}.
     *
     * @param keyFile the path to the local 32-byte key file
     * @param random the process's {@link SecureRandom}, which makes every IV and the key
     * @param storages creates the key file owner-only and reads it: the port of the storage of secrets, which refuses a key file that is not a regular file or is empty
     * @param aadPrefix the first part of the additional data of every value; there is no default. Changing it makes every value sealed before unreadable
     * @throws NullPointerException when any argument is {@code null}
     * @throws IllegalArgumentException when {@code keyFile} has no parent directory or {@code aadPrefix} contains a NUL character
     */
    public LocalFileSealer(Path keyFile, SecureRandom random, PrivateStorage storages, String aadPrefix) {
        this.keyFile = Objects.requireNonNull(keyFile, "keyFile");
        Path normalized = keyFile.toAbsolutePath().normalize();
        Path rawName = keyFile.getFileName();
        if (normalized.getParent() == null || rawName == null || ".".equals(rawName.toString()) || "..".equals(rawName.toString())) {
            throw new IllegalArgumentException("keyFile must have a parent directory: " + keyFile);
        }
        this.random = Objects.requireNonNull(random, "random");
        this.storages = Objects.requireNonNull(storages, "storages");
        this.aadPrefix = Objects.requireNonNull(aadPrefix, "aadPrefix");
        if (aadPrefix.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("aadPrefix must not contain NUL");
        }
    }

    @Override
    public SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad) {
        Objects.requireNonNull(plaintext, "plaintext");
        byte[] additional = additionalData(name, aad);
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] key = key(true);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(additional);
            byte[] sealed = cipher.doFinal(plaintext);
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return new SealedValue(FORMAT.tag + "." + encoder.encodeToString(iv) + "." + encoder.encodeToString(sealed));
        } catch (GeneralSecurityException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE, cause);
        } finally {
            SecretValue.clear(key);
        }
    }

    @Override
    public byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad) {
        Objects.requireNonNull(sealed, "sealed");
        byte[] additional = additionalData(name, aad);
        String[] parts = PARTS.split(sealed.text(), -1);
        if (parts.length != 3 || !FORMAT.isTaggedAs(parts[0])) {
            throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE);
        }
        byte[] key = key(false);
        try {
            if (parts[1].length() != ENCODED_IV_LENGTH) {
                throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE);
            }
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] iv = decoder.decode(parts[1]);
            if (iv.length != IV_BYTES) {
                throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(additional);
            return cipher.doFinal(decoder.decode(parts[2]));
        } catch (GeneralSecurityException | IllegalArgumentException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE, cause);
        } finally {
            SecretValue.clear(key);
        }
    }

    /** name, then every entry of the data in key order, each separated by a NUL so one field cannot run into the next. */
    private byte[] additionalData(SecretName name, Map<String, String> aad) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(aad, "aad");
        TreeMap<String, String> sorted = sortedAad(aad);
        StringBuilder text = new StringBuilder(aadPrefix).append('\u0000').append(FORMAT.tag).append('\u0000').append(name.value());
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            text.append('\u0000').append(entry.getKey()).append('\u0000').append(entry.getValue());
        }
        return strictUtf8(text.toString());
    }

    private static TreeMap<String, String> sortedAad(Map<String, String> aad) {
        TreeMap<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : aad.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null) {
                throw new IllegalArgumentException("AAD keys and values must not be null");
            }
            if (key.indexOf('\u0000') >= 0 || value.indexOf('\u0000') >= 0) {
                throw new IllegalArgumentException("AAD keys and values must not contain NUL");
            }
            sorted.put(key, value);
        }
        return sorted;
    }

    private static byte[] strictUtf8(String value) {
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            byte[] out = new byte[encoded.remaining()];
            encoded.get(out);
            return out;
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException("AAD text must be valid UTF-16 without unpaired surrogates", invalid);
        }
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
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE);
        }
        try {
            Path folder = keyFile.toAbsolutePath().normalize().getParent();
            storages.createFolder(folder);
            storages.requireSafeFolder(folder);
            Path temporary = storages.createDraft(keyFile);
            boolean handedToAtomic = false;
            try {
                writeFreshKey(temporary);
                handedToAtomic = true;
                if (!AtomicFiles.createNew(temporary, keyFile)) {
                    // Another process created it between our read and now; the key below is read from the winner's file.
                    LOG.debug("The key file was created by another process first; its key is used.");
                }
            } finally {
                if (!handedToAtomic) {
                    discard(temporary);
                }
            }
        } catch (IOException | SecretStorageException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE, cause);
        }
        byte[] created = readKey();
        if (created == null) {
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE);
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
        try {
            SecretValue key = storages.readSecret(keyFile);
            try {
                if (key.length() != KEY_BYTES) {
                    throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE);
                }
                return key.revealBytes();
            } finally {
                key.destroy(); // the value read from the file is an intermediate; the caller clears the copy it is given
            }
        } catch (NoSuchFileException missing) {
            if (Files.exists(keyFile, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE, missing);
            }
            return null;
        } catch (IOException | SecretStorageException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE, cause);
        }
    }
}
