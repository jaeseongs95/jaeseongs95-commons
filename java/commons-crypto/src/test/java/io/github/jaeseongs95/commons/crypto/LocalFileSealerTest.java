// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class LocalFileSealerTest {
    private static final String PREFIX = "test.seal";
    private static final SecretName NAME = new SecretName("provider.key");
    private static final Map<String, String> AAD = Map.of("scope", "pc", "scope_id", "local", "fingerprint", "sha256:abc");

    /** The sealer with a random source of its own. */
    private static LocalFileSealer sealerAt(Path file) {
        return new LocalFileSealer(file, new SecureRandom(), storageAt(file), PREFIX);
    }

    private static LocalPrivateStorage storageAt(Path file) {
        return assertDoesNotThrow(() -> TestStorages.trusting(file));
    }

    /** JUnit deletes this folder, and everything the test put in it, after each test. */
    @TempDir
    private Path folder;

    /** A key file in a folder of its own: a test that needs two keys calls this twice. */
    private Path keyFile() throws Exception {
        return Files.createTempDirectory(folder, "seal-").resolve("service").resolve("data.key");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0188")
    void aValueOpensUnderTheSameNameAndDataAndNotOtherwise() throws Exception {
        LocalFileSealer sealer = sealerAt(keyFile());
        byte[] secret = "sk-test-secret-value".getBytes(StandardCharsets.UTF_8);
        SealedValue sealed = sealer.seal(NAME, secret, AAD);
        assertFalse(sealed.text().contains("sk-test"));
        assertArrayEquals(secret, sealer.open(sealed, NAME, AAD));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(sealed, new SecretName("provider.other"), AAD)).failure());
        Map<String, String> otherScope = Map.of("scope", "pc", "scope_id", "other", "fingerprint", "sha256:abc");
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(sealed, NAME, otherScope)).failure());
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(sealed, NAME, Map.of("scope", "pc"))).failure());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0189")
    void everySealUsesAFreshIvSoTheSameValueSealsDifferently() throws Exception {
        LocalFileSealer sealer = sealerAt(keyFile());
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            texts.add(sealer.seal(NAME, "same".getBytes(StandardCharsets.UTF_8), AAD).text());
        }
        assertEquals(20, texts.stream().distinct().count());
        assertEquals(20, texts.stream().map(t -> t.split("\\.")[1]).distinct().count(), "twenty different IVs");
        assertEquals(12, Base64.getUrlDecoder().decode(texts.getFirst().split("\\.")[1]).length, "96-bit IV");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0001")
    void aTamperedOrForeignValueDoesNotOpen() throws Exception {
        LocalFileSealer sealer = sealerAt(keyFile());
        String sealed = sealer.seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD).text();
        String[] parts = sealed.split("\\.");
        byte[] body = Base64.getUrlDecoder().decode(parts[2]);
        body[0] ^= 1;
        String flipped = parts[0] + "." + parts[1] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(body);
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(new SealedValue(flipped), NAME, AAD)).failure());
        for (String bad : new String[] {"v2." + parts[1] + "." + parts[2], "v1.only", "garbage", "v1..", parts[0] + ".!!!." + parts[2]}) {
            assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(new SealedValue(bad), NAME, AAD)).failure(), bad);
        }
        LocalFileSealer otherKey = sealerAt(keyFile());
        otherKey.seal(NAME, new byte[] {1}, AAD);
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> otherKey.open(new SealedValue(sealed), NAME, AAD)).failure(),
                "a value sealed under one key file does not open under another");
    }

    /** The prefix is part of the additional data: the same key opens a value only under the prefix that sealed it. */
    @Test
    @VeridgerCase("CF-TC-SEC-0190")
    void aValueDoesNotOpenUnderAnotherPrefix() throws Exception {
        Path file = keyFile();
        SealedValue sealed = sealerAt(file).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD);
        LocalFileSealer other = new LocalFileSealer(file, new SecureRandom(), storageAt(file), "other.seal");
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> other.open(sealed, NAME, AAD)).failure());
    }

    /** The stored form and its additional data, taken apart with the JDK's cipher alone: values sealed by an earlier release stay readable only while this holds. */
    @Test
    @VeridgerCase("CF-TC-SEC-0191")
    void theAdditionalDataIsThePrefixTheFormTheNameAndTheDataInKeyOrderSeparatedByNul() throws Exception {
        Path file = keyFile();
        SealedValue sealed = sealerAt(file).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), Map.of("b", "2", "a", "1"));
        String[] parts = sealed.text().split("\\.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Files.readAllBytes(file), "AES"), new GCMParameterSpec(128, Base64.getUrlDecoder().decode(parts[1])));
        cipher.updateAAD("test.seal\u0000v1\u0000provider.key\u0000a\u00001\u0000b\u00002".getBytes(StandardCharsets.UTF_8));

        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), cipher.doFinal(Base64.getUrlDecoder().decode(parts[2])));
    }

    /**
     * The key file is the 32 random bytes as they are, and the stored form of a value for that key and IV is this text: a key file and a sealed value that exist keep opening as long
     * as both hold. The text was computed apart from this class with the JDK's cipher.
     */
    // TODO-CASE The bytes of the key file and of a sealed value are fixed.
    @Test
    void theBytesOfTheKeyFileAndOfASealedValueAreFixed() throws Exception {
        Path file = keyFile();
        SecureRandom counting = new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                int from = bytes.length == 32 ? 0 : 100;
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) (from + i);
                }
            }
        };
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) i;
        }
        String stored = "v1.ZGVmZ2hpamtsbW5v.PnqyExwcTKxOnMgHO_WQCnIiRlNg";

        SealedValue sealed = new LocalFileSealer(file, counting, storageAt(file), PREFIX).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), Map.of("a", "1", "b", "2"));

        assertArrayEquals(key, Files.readAllBytes(file));
        assertEquals(stored, sealed.text());
        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), sealerAt(file).open(new SealedValue(stored), NAME, Map.of("a", "1", "b", "2")));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0192")
    void openingAValueNeverMakesAKey() throws Exception {
        Path file = keyFile();
        SealedValue early = new SealedValue("v1.AAAAAAAAAAAAAAAA.AAAAAAAAAAAAAAAAAAAAAA");
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, assertThrows(SecretSealException.class, () -> sealerAt(file).open(early, NAME, AAD)).failure());
        assertFalse(Files.exists(file));
    }

    /** A later seal that made another key would leave every value sealed before it unreadable. */
    @Test
    @VeridgerCase("CF-TC-SEC-0193")
    void theFirstSealMakesTheKeyAndLaterSealsKeepIt() throws Exception {
        Path file = keyFile();
        sealerAt(file).seal(NAME, new byte[] {1}, AAD);
        byte[] key = Files.readAllBytes(file);
        assertEquals(32, key.length);
        sealerAt(file).seal(NAME, new byte[] {2}, AAD);
        assertArrayEquals(key, Files.readAllBytes(file));
        assertNoDraftBeside(file, true);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0194")
    void aKeyFileOfTheWrongSizeIsAKeyUnavailableAndIsNeverReplaced() throws Exception {
        Path file = keyFile();
        sealerAt(file).seal(NAME, new byte[] {1}, AAD);
        Files.write(file, new byte[5]);
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, assertThrows(SecretSealException.class, () -> sealerAt(file).seal(NAME, new byte[] {1}, AAD)).failure());
        assertArrayEquals(new byte[5], Files.readAllBytes(file), "a damaged key file is left for its owner to restore");
    }

    /** Without hard links the lock file of the writers' turns stays beside the key ({@code AtomicFiles}); nothing else does. */
    private static void assertNoDraftBeside(Path file, boolean hardLinks) throws IOException {
        String key = file.getFileName().toString();
        List<String> expected = hardLinks ? List.of(key) : List.of("." + key + ".lock", key);
        try (var entries = Files.list(file.getParent())) {
            assertEquals(expected, entries.map(entry -> entry.getFileName().toString()).sorted().toList(), "no draft is left beside the key");
        }
    }

    /** An empty key file is the port's own refusal, and the sealer answers it as it answers a key of the wrong size: the key is unavailable, and it is never replaced. */
    @Test
    @VeridgerCase("CF-TC-SEC-0195")
    void anEmptyKeyFileIsAKeyUnavailableAndIsNeverReplaced() throws Exception {
        Path file = keyFile();
        sealerAt(file).seal(NAME, new byte[] {1}, AAD);
        Files.write(file, new byte[0]);
        SecretSealException onSeal = assertThrows(SecretSealException.class, () -> sealerAt(file).seal(NAME, new byte[] {1}, AAD));
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, onSeal.failure());
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EMPTY,
                assertInstanceOf(SecretStorageException.class, onSeal.getCause()).failure(), "the port's reason is the cause");
        assertEquals(0, Files.size(file), "an empty key file is left for its owner to restore");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0008")
    void aadNulAndNullEntriesAreRefusedWithoutCreatingAKeyFile() throws Exception {
        Path file = keyFile();
        LocalFileSealer sealer = sealerAt(file);
        assertThrows(IllegalArgumentException.class, () -> new LocalFileSealer(file, new SecureRandom(), storageAt(file), "bad\u0000prefix"));
        Path root = file.toAbsolutePath().getRoot();
        for (Path invalidKey : List.of(Path.of(""), folder.resolve("sub").resolve("..").resolve("data.key"), root, root.resolve("."), folder.resolve("."), folder.resolve(".."))) {
            assertThrows(IllegalArgumentException.class, () -> new LocalFileSealer(invalidKey, new SecureRandom(), storageAt(file), PREFIX), invalidKey.toString());
        }

        Map<String, String> nulInKey = Map.of("a\u0000b", "1");
        Map<String, String> nulInValue = Map.of("a", "1\u0000b\u00002");
        Map<String, String> unpairedSurrogateKey = Map.of("bad\uD800", "1");
        Map<String, String> unpairedSurrogateValue = Map.of("a", "bad\uDC00");
        Map<String, String> nullKey = new HashMap<>();
        nullKey.put(nullValue(), "1");
        Map<String, String> nullValue = new HashMap<>();
        nullValue.put("a", nullValue());

        for (Map<String, String> invalid : List.of(nulInKey, nulInValue, unpairedSurrogateKey, unpairedSurrogateValue, nullKey, nullValue)) {
            assertThrows(IllegalArgumentException.class, () -> sealer.seal(NAME, new byte[] {1}, invalid));
            assertFalse(Files.exists(file), "invalid seal must not create a key file");
        }

        SealedValue valid = sealer.seal(NAME, "payload".getBytes(StandardCharsets.UTF_8), Map.of("a", "1", "b", "2"));
        for (Map<String, String> invalid : List.of(nulInKey, nulInValue, unpairedSurrogateKey, unpairedSurrogateValue, nullKey, nullValue)) {
            assertThrows(IllegalArgumentException.class, () -> sealer.open(valid, NAME, invalid));
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0196")
    @ValueSource(ints = {0, 8, 11, 13, 16, 1024})
    void nonStandardIvLengthsAreRefusedAsUnreadable(int ivBytes) throws Exception {
        Path file = keyFile();
        LocalFileSealer sealer = sealerAt(file);
        SealedValue valid = sealer.seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD);
        String ciphertext = valid.text().split("\\.")[2];

        byte[] wrongIv = new byte[ivBytes];
        for (int i = 0; i < ivBytes; i++) {
            wrongIv[i] = (byte) (i + 1);
        }
        String encodedWrongIv = Base64.getUrlEncoder().withoutPadding().encodeToString(wrongIv);
        SealedValue forged = new SealedValue("v1." + encodedWrongIv + "." + ciphertext);
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(forged, NAME, AAD)).failure());

        if (ivBytes == 16) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Files.readAllBytes(file), "AES"), new GCMParameterSpec(128, wrongIv));
            cipher.updateAAD("test.seal\u0000v1\u0000provider.key".getBytes(StandardCharsets.UTF_8));
            byte[] realCiphertext = cipher.doFinal("value".getBytes(StandardCharsets.UTF_8));
            SealedValue real16ByteIv = new SealedValue("v1." + encodedWrongIv + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(realCiphertext));
            assertEquals(SecretSealFailure.SECRET_UNREADABLE, assertThrows(SecretSealException.class, () -> sealer.open(real16ByteIv, NAME, Map.of())).failure(),
                    "even a cryptographically valid 16-byte IV GCM token is refused");
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0197")
    void aDanglingSymbolicLinkKeyFileIsRefusedAsKeyUnavailable() throws Exception {
        Path dir = Files.createTempDirectory(folder, "dangling-");
        Path link = LinkFixtures.symbolicLink(dir.resolve("data.key"), dir.resolve("missing.key"));
        LocalFileSealer sealer = sealerAt(link);

        SecretSealException onSeal = assertThrows(SecretSealException.class, () -> sealer.seal(NAME, new byte[] {1}, AAD));
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, onSeal.failure());
        assertInstanceOf(NoSuchFileException.class, onSeal.getCause());

        SecretSealException onOpen = assertThrows(SecretSealException.class, () -> sealer.open(new SealedValue("v1.AAAAAAAAAAAAAAAA.AAAAAAAAAAAAAAAAAAAAAA"), NAME, AAD));
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, onOpen.failure());
        assertInstanceOf(NoSuchFileException.class, onOpen.getCause());
        assertTrue(Files.isSymbolicLink(link), "dangling symlink is never replaced");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0198")
    void readKeyDelegatesDirectlyToPrivateStorageWithoutExistencePreCheck() {
        Path nonExistent = folder.resolve("virtual-only").resolve("data.key");
        byte[] fixedKey = new byte[32];
        new SecureRandom().nextBytes(fixedKey);
        AtomicInteger readCalls = new AtomicInteger();

        PrivateStorage directStorage = new DirectKeyStorage(fixedKey, readCalls);
        LocalFileSealer sealer = new LocalFileSealer(nonExistent, new SecureRandom(), directStorage, PREFIX);

        SealedValue sealed = sealer.seal(NAME, "direct".getBytes(StandardCharsets.UTF_8), AAD);
        assertArrayEquals("direct".getBytes(StandardCharsets.UTF_8), sealer.open(sealed, NAME, AAD));
        assertEquals(2, readCalls.get());
        assertFalse(Files.exists(nonExistent));
    }

    @NullMarked
    private record DirectKeyStorage(byte[] fixedKey, AtomicInteger readCalls) implements PrivateStorage {
        @Override
        public void createFolder(Path folder) {
            throw new AssertionError("should not create folder when readSecret already provides the key");
        }

        @Override
        public void requireSafeFolder(Path folder) {
            throw new AssertionError("should not require folder");
        }

        @Override
        public SecretValue readSecret(Path file) {
            readCalls.incrementAndGet();
            return SecretValue.ofBytes(fixedKey);
        }

        @Override
        public void writeSecret(Path file, byte[] content, AtomicFiles.Existing existing) {
            throw new AssertionError("should not write a secret");
        }
    }

    /**
     * The key file must already be owner-only when its 32 bytes arrive. The fixture records the real file at the moment of
     * each write, so a creation that writes first and restricts afterward (the window in question) fails here on every platform.
     */
    @Test
    @VeridgerCase("CF-TC-SEC-0199")
    void theKeyFileIsOwnerOnlyBeforeAnyOfItsBytesAreWritten() throws Exception {
        ObservedFileSystem observing = new ObservedFileSystem(FileSystems.getDefault());
        Path file = observing.wrap(Files.createTempDirectory(folder, "seal-")).resolve("service").resolve("data.key");
        LocalFileSealer sealer = sealerAt(file);
        sealer.seal(NAME, new byte[] {1}, AAD);

        List<ObservedFileSystem.Observation> writes = observing.observations();
        assertEquals(1, writes.size(), "one write of the key: " + writes);
        ObservedFileSystem.Observation write = writes.getFirst();
        assertEquals(0, write.sizeBefore(), "nothing was in the file before the owner-only state: " + write);
        assertTrue(write.ownerOnly(), "the key file allows others when its bytes are written: " + write.access());
        assertTrue(ObservedFileSystem.ownerOnly(file), "the finished key file: " + ObservedFileSystem.describeAccess(file));
    }

    /**
     * A key that is only in the cache of the system is lost by a power cut, and every value sealed with it with it. The bytes are forced before the file gets the key's name, and the
     * folder's entry after it where the system opens a folder as a channel.
     */
    // TODO-CASE The bytes of a new key and then its folder entry are forced to the device.
    @ParameterizedTest(name = "hard links: {0}")
    @ValueSource(booleans = {true, false})
    void aNewKeyIsForcedToTheDeviceBeforeAndAfterItGetsItsName(boolean hardLinks) throws Exception {
        ObservedFileSystem observing = new ObservedFileSystem(FileSystems.getDefault());
        if (!hardLinks) {
            observing.withoutHardLinks();
        }
        Path real = Files.createTempDirectory(folder, "seal-");
        sealerAt(observing.wrap(real).resolve("service").resolve("data.key")).seal(NAME, new byte[] {1}, AAD);

        List<String> expected = new ArrayList<>(List.of("force 32", "name data.key"));
        if (foldersOpenAsChannels(real)) {
            expected.add("force folder service");
        }
        assertEquals(expected, observing.durability());
    }

    private static boolean foldersOpenAsChannels(Path folder) {
        try (FileChannel _ = FileChannel.open(folder, StandardOpenOption.READ)) {
            return true;
        } catch (IOException notOpenable) {
            return false;
        }
    }

    /** A file system without hard links (FAT, exFAT) is no reason to have no key: the draft is moved into the name. */
    @Test
    @VeridgerCase("CF-TC-SEC-0200")
    void theKeyIsCreatedOnAFileSystemWithoutHardLinks() throws Exception {
        ObservedFileSystem observing = new ObservedFileSystem(FileSystems.getDefault());
        observing.withoutHardLinks();
        Path file = observing.wrap(Files.createTempDirectory(folder, "seal-")).resolve("service").resolve("data.key");
        SealedValue sealed = sealerAt(file).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD);
        assertEquals(32, Files.size(file));
        assertTrue(ObservedFileSystem.ownerOnly(file), ObservedFileSystem.describeAccess(file));
        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), sealerAt(file).open(sealed, NAME, AAD));
        assertNoDraftBeside(file, false);
    }

    /**
     * Another process makes the key between this one's look for it and its own publication: the random source, which the sealer asks for its key bytes in that window, runs the other
     * one to its end. The first key stays and both values open with it, with hard links and without.
     */
    @ParameterizedTest(name = "hard links: {0}")
    @VeridgerCase("CF-TC-SEC-0201")
    @ValueSource(booleans = {true, false})
    void aKeyThatAnotherProcessMadeFirstIsUsedAndNotReplaced(boolean hardLinks) throws Exception {
        ObservedFileSystem files = new ObservedFileSystem(FileSystems.getDefault());
        if (!hardLinks) {
            files.withoutHardLinks();
        }
        Path file = files.wrap(Files.createTempDirectory(folder, "seal-")).resolve("service").resolve("data.key");
        AtomicReference<@Nullable SealedValue> first = new AtomicReference<>();
        AtomicReference<byte[]> firstKey = new AtomicReference<>();
        SecureRandom whileTheOtherFinishes = new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                super.nextBytes(bytes);
                if (bytes.length == 32) {
                    first.set(sealerAt(file).seal(NAME, "first".getBytes(StandardCharsets.UTF_8), AAD));
                    firstKey.set(assertDoesNotThrow(() -> Files.readAllBytes(file)));
                }
            }
        };
        SealedValue second = new LocalFileSealer(file, whileTheOtherFinishes, storageAt(file), PREFIX).seal(NAME, "second".getBytes(StandardCharsets.UTF_8), AAD);
        SealedValue made = Objects.requireNonNull(first.get(), "the other process made its key in the window");
        assertArrayEquals(firstKey.get(), Files.readAllBytes(file), "the first key is not replaced");
        assertArrayEquals("first".getBytes(StandardCharsets.UTF_8), sealerAt(file).open(made, NAME, AAD));
        assertArrayEquals("second".getBytes(StandardCharsets.UTF_8), sealerAt(file).open(second, NAME, AAD));
        assertNoDraftBeside(file, hardLinks);
    }

    /**
     * The storage trusts the PC: a key file that was opened to other accounts after its creation is read as it is, and is not repaired. It is opened by the means its file
     * store has: permission bits, or an entry of an access list.
     */
    @Test
    @VeridgerCase("CF-TC-SEC-0202")
    void aKeyFileThatOthersMayReadIsStillReadAndNotRepaired() throws Exception {
        Path file = keyFile();
        SealedValue sealed = sealerAt(file).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD);
        ForeignAccess.grantRead(file);
        String opened = ObservedFileSystem.describeAccess(file);
        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), sealerAt(file).open(sealed, NAME, AAD));
        assertEquals(opened, ObservedFileSystem.describeAccess(file), "nothing is repaired");
    }

    /** On every system that makes a symbolic link to a file; Windows without the privilege fails it with that refusal (LinkFixtures). */
    @Test
    @VeridgerCase("CF-TC-SEC-0203")
    void aKeyFileThatIsASymbolicLinkIsFollowed() throws Exception {
        Path file = keyFile();
        SealedValue sealed = sealerAt(file).seal(NAME, "value".getBytes(StandardCharsets.UTF_8), AAD);
        Path link = file.resolveSibling("link.key");
        LinkFixtures.symbolicLink(link, file);
        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), sealerAt(link).open(sealed, NAME, AAD));
    }

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
    }
}
