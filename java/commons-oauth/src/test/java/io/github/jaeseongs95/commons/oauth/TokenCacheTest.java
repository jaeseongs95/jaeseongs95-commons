// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.PrivateRecordFolder;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccounts;
import io.github.jaeseongs95.commons.test.Awaiting;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The records of the token cache: their names and bytes, what is a hit, what is refused and what is deleted. */
@VeridgerKind("UNIT")
class TokenCacheTest {

    private static final String RESOURCE = "https://mcp.example/mcp";
    private static final String ISSUER = "https://issuer.example";
    private static final String IDENTITY = RESOURCE + "\u0000" + RESOURCE + "\u0000" + ISSUER;
    private static final Duration PATIENCE = Duration.ofSeconds(30);

    @TempDir
    Path root;

    private Path directory;

    @BeforeEach
    void prepare() throws IOException {
        directory = TestFolders.directory(root, "home");
    }

    private static TokenCache.Entry entry(String clientId, String accessToken) {
        return new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, clientId, "http://127.0.0.1:1/callback", "https://issuer.example/token", accessToken, "refresh", 1000L);
    }

    private List<Path> files(String prefix) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(path -> path.getFileName().toString().startsWith(prefix)).toList();
        }
    }

    // TODO-CASE The names and the bytes of the lock, index and token records are fixed, with a null written where there is no value.
    @Test
    void theNamesAndBytesOfTheRecordsAreFixed() throws IOException {
        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            locked.write(new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "client-1", "http://127.0.0.1:1/callback", "https://issuer.example/token", "access-1", null, null));
        }
        String digest = Digests.sha256Hex(IDENTITY);
        assertThat(directory.resolve("lock-" + digest + ".lck")).exists();
        assertThat(directory.resolve("index-" + digest + ".json")).hasContent("{\"client_id\":\"client-1\"}");
        assertThat(Files.readString(directory.resolve("token-" + Digests.sha256Hex(IDENTITY + "\u0000client-1") + ".json"), StandardCharsets.UTF_8))
                .isEqualTo("{\"requested_resource\":\"" + RESOURCE + "\",\"resource\":\"" + RESOURCE + "\",\"issuer\":\"" + ISSUER
                        + "\",\"client_id\":\"client-1\",\"redirect_uri\":\"http://127.0.0.1:1/callback\",\"token_endpoint\":\"https://issuer.example/token\","
                        + "\"access_token\":\"access-1\",\"refresh_token\":null,\"expires_at_epoch_millis\":null}");
    }

    // TODO-CASE A record is written, read back and replaced, the record of a replaced client is deleted, and no secret is in a text form.
    @Test
    void writesReadsAndReplaces() throws IOException {
        TokenCache cache = TestFolders.cache(directory);
        assertThat(cache.directory()).isEqualTo(directory.toAbsolutePath());

        try (TokenCache.Locked locked = cache.lock(RESOURCE, RESOURCE, ISSUER)) {
            assertThat(locked.read()).isEmpty();
            locked.write(entry("client-1", "access-1"));
            assertThat(locked.read()).contains(entry("client-1", "access-1"));
            assertThat(locked.read().orElseThrow().toString()).doesNotContain("access-1").doesNotContain("refresh");
            assertThat(files("token-")).hasSize(1);

            locked.write(entry("client-1", "access-1b"));
            assertThat(files("token-")).as("the same registration is written over itself").hasSize(1);

            locked.write(entry("client-2", "access-2"));
            assertThat(files("token-")).as("the record of the replaced registration is deleted").hasSize(1);
            assertThat(locked.read()).contains(entry("client-2", "access-2"));
        }
        assertThat(files("index-")).hasSize(1);
        assertThat(files("lock-")).hasSize(1);
    }

    // TODO-CASE Invalidation deletes the record and its index and does nothing when there is none.
    @Test
    void invalidateDeletesTheRecord() throws IOException {
        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            locked.invalidate();
            locked.write(entry("client-1", "access-1"));
            locked.invalidate();

            assertThat(files("token-")).isEmpty();
            assertThat(files("index-")).isEmpty();
            assertThat(locked.read()).isEmpty();

            locked.write(entry("client-2", "access-2"));
            Files.delete(files("token-").getFirst());
            locked.invalidate();
            assertThat(files("index-")).isEmpty();
        }
    }

    // TODO-CASE With an index that names no client, invalidation deletes the records of the same identity and no other, so that no refresh token stays.
    @Test
    void invalidateWithADamagedIndexDeletesTheRecordsOfTheIdentity() throws IOException {
        TokenCache cache = TestFolders.cache(directory);
        String other = "https://other.example/mcp";
        try (TokenCache.Locked locked = cache.lock(other, other, ISSUER)) {
            locked.write(new TokenCache.Entry(other, other, ISSUER, "client-9", "http://127.0.0.1:1/callback", "https://issuer.example/token", "access-9", "r", 1L));
        }
        Path kept = files("token-").getFirst();
        try (TokenCache.Locked locked = cache.lock(RESOURCE, RESOURCE, ISSUER)) {
            for (String damaged : List.of("malformed", "{\"client_id\":\" \"}", "{}", "null")) {
                locked.write(entry("client-1", "access-1"));
                Path index = directory.resolve("index-" + Digests.sha256Hex(IDENTITY) + ".json");
                Files.writeString(index, damaged);

                locked.invalidate();

                assertThat(index).as(damaged).doesNotExist();
                assertThat(files("token-")).as(damaged).containsExactly(kept);
            }
        }
    }

    // TODO-CASE A record of another identity, or without what a sign-in needs, is refused and nothing is written.
    @Test
    void writeRefusesAMismatchedOrIncompleteRecord() throws IOException {
        String other = "https://other.example/mcp";
        List<TokenCache.Entry> refused = List.of(
                new TokenCache.Entry(other, RESOURCE, ISSUER, "c", "r", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, other, ISSUER, "c", "r", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, other, "c", "r", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "", "r", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, " ", "r", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", "", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", "r", " ", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", "r", "t", "", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", " ", "t", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", "r", "", "a", "x", 1L),
                new TokenCache.Entry(RESOURCE, RESOURCE, ISSUER, "c", "r", "t", " ", "x", 1L));

        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            for (TokenCache.Entry entry : refused) {
                assertThatThrownBy(() -> locked.write(entry)).isInstanceOf(IOException.class).hasMessageContaining("does not match");
            }
            assertThat(files("token-")).isEmpty();
            assertThat(files("index-")).isEmpty();
        }
    }

    // TODO-CASE A damaged index or record, another identity or a missing value is no cache hit.
    @Test
    void readIgnoresUnusableRecords() throws IOException {
        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            locked.write(entry("client-1", "access-1"));
            Path index = files("index-").getFirst();
            Path token = files("token-").getFirst();
            String good = Files.readString(token);
            String goodIndex = Files.readString(index);

            for (String damaged : List.of("not json", "{\"client_id\":\"\"}", "{}", "{\"client_id\":\"client-other\"}", "null")) {
                Files.writeString(index, damaged);
                assertThat(locked.read()).as(damaged).isEmpty();
            }

            Files.writeString(index, goodIndex);
            assertThat(locked.read()).isPresent();
            Files.writeString(token, "not json");
            assertThat(locked.read()).as("a damaged record").isEmpty();
            Map<String, List<String>> unusable = Map.of("requested_resource", List.of("\"https://x.example\""), "resource", List.of("\"https://x.example\""),
                    "issuer", List.of("\"https://x.example\""), "client_id", List.of("\"client-9\""), "access_token", List.of("null", "\" \""),
                    "token_endpoint", List.of("null", "\" \""), "redirect_uri", List.of("null", "\" \""));
            for (Map.Entry<String, List<String>> field : unusable.entrySet()) {
                for (String value : field.getValue()) {
                    String record = good.replaceFirst("\"" + field.getKey() + "\":\"[^\"]*\"", "\"" + field.getKey() + "\":" + value);
                    assertThat(record).isNotEqualTo(good);
                    Files.writeString(token, record);
                    assertThat(locked.read()).as("a record whose %s is %s", field.getKey(), value).isEmpty();
                }
            }
            Files.writeString(token, "null");
            assertThat(locked.read()).as("a record that is null").isEmpty();

            Files.writeString(token, good);
            assertThat(locked.read()).as("and the good record is read again").isPresent();
        }
    }

    // TODO-CASE A write succeeds when the previous index is corrupt, blank or names a record that is gone.
    @Test
    void writeHandlesCorruptBlankOrOrphanedPreviousIndex() throws IOException {
        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            locked.write(entry("client-1", "access-1"));
            Path index = files("index-").getFirst();

            Files.writeString(index, "not-json");
            locked.write(entry("client-2", "access-2"));
            assertThat(locked.read()).contains(entry("client-2", "access-2"));

            Files.writeString(index, "{\"client_id\":\"   \"}");
            locked.write(entry("client-3", "access-3"));
            assertThat(locked.read()).contains(entry("client-3", "access-3"));

            for (Path token : files("token-")) {
                Files.delete(token);
            }
            locked.write(entry("client-4", "access-4"));
            assertThat(locked.read()).contains(entry("client-4", "access-4"));
            assertThat(files("token-")).hasSize(1);
        }
    }

    // TODO-CASE A record of exactly the largest size is read, and one byte more is refused rather than read.
    @Test
    void anOversizedRecordIsRefused() throws IOException {
        try (TokenCache.Locked locked = TestFolders.cache(directory).lock(RESOURCE, RESOURCE, ISSUER)) {
            locked.write(entry("client-1", "access-1"));
            Path index = files("index-").getFirst();
            String good = Files.readString(index);
            Files.writeString(index, good + " ".repeat(TestFolders.MAX_RECORD_BYTES - good.length()));
            assertThat(locked.read()).isPresent();
            Files.writeString(index, good + " ".repeat(TestFolders.MAX_RECORD_BYTES + 1 - good.length()));

            assertThatThrownBy(locked::read).isInstanceOf(IOException.class).hasMessageContaining("size of a private record is invalid");
        }
    }

    // TODO-CASE A record or index that cannot be serialized fails as an IOException that says which, and no index is written.
    @Test
    void writeWrapsSerializationFailures() throws IOException {
        JacksonException failure = JsonFaults.sample();
        for (int failing : List.of(1, 2)) {
            Path folder = TestFolders.directory(root, "serialization-" + failing);
            TokenCache cache = new TokenCache(new PrivateRecordFolder(folder, new FileProtection.Unprotected(), Files.getOwner(folder.getParent().getParent()),
                    WellKnownAccounts.host()), JsonFaults.failingWrite(failing, failure), TestFolders.LOCK_WAIT, TestFolders.MAX_RECORD_BYTES);
            try (TokenCache.Locked locked = cache.lock(RESOURCE, RESOURCE, ISSUER)) {
                assertThatThrownBy(() -> locked.write(entry("client-1", "access-1"))).isInstanceOf(IOException.class)
                        .hasMessageContaining((failing == 1 ? "record" : "index") + " could not be serialized")
                        .hasCause(failure);
            }
            assertThat(folder.resolve("index-" + Digests.sha256Hex(IDENTITY) + ".json")).doesNotExist();
            assertThat(folder.resolve("token-" + Digests.sha256Hex(IDENTITY + "\u0000client-1") + ".json").toFile().exists()).isEqualTo(failing == 2);
        }
    }

    // TODO-CASE The lock of an identity has one holder at a time; a wait past its limit is refused as busy and names the lock file.
    @Test
    void theLockIsExclusiveAndItsWaitHasALimit() throws Exception {
        TokenCache hurried = TestFolders.cache(directory, new FileProtection.Unprotected(), Duration.ofMillis(300));
        try (TokenCache.Locked held = hurried.lock(RESOURCE, RESOURCE, ISSUER); ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<TokenCache.Locked> second = pool.submit(() -> hurried.lock(RESOURCE, RESOURCE, ISSUER));
            assertThatThrownBy(() -> second.get(PATIENCE.toSeconds(), TimeUnit.SECONDS)).hasCauseInstanceOf(FileLocks.Busy.class)
                    .rootCause().hasMessageContaining(".lck").hasMessageContaining("300 ms");
            assertThat(held.read()).as("the holder still holds and reads").isEmpty();
        }
        try (TokenCache.Locked again = hurried.lock(RESOURCE, RESOURCE, ISSUER)) {
            assertThat(again.read()).as("the next holder gets the lock").isEmpty();
        }
    }

    // TODO-CASE A thread interrupted while it waits for the lock stops with an IOException and keeps its interrupt.
    @Test
    void waitingForTheLockCanBeInterrupted() throws Exception {
        TokenCache cache = TestFolders.cache(directory);
        AtomicReference<@Nullable Throwable> failure = new AtomicReference<>();
        AtomicReference<@Nullable Boolean> interrupted = new AtomicReference<>();
        try (TokenCache.Locked held = cache.lock(RESOURCE, RESOURCE, ISSUER)) {
            Thread waiting = Thread.ofPlatform().start(() -> {
                try (TokenCache.Locked second = cache.lock(RESOURCE, RESOURCE, ISSUER)) {
                    failure.set(new AssertionError("locked " + second));
                } catch (IOException refused) {
                    failure.set(refused);
                }
                interrupted.set(Thread.currentThread().isInterrupted());
            });
            Awaiting.until(() -> JsonFaults.waitsForAFileLock(waiting), PATIENCE, "the second holder waits for the lock");
            waiting.interrupt();
            assertThat(waiting.join(PATIENCE)).isTrue();
            assertThat(held.read()).isEmpty();
        }
        assertThat(failure.get()).isInstanceOf(IOException.class).hasMessageContaining("interrupted while waiting for the lock");
        assertThat(interrupted.get()).isTrue();
    }
}
