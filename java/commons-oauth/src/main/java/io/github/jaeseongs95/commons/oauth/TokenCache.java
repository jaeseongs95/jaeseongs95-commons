// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.securefiles.PrivateRecordFolder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cached credentials of OAuth sign-ins, shared by every program of one account. One credential belongs to the identity of a requested resource, the resource as its server
 * names it and the issuer; who holds the lock of an identity ({@link #lock}) reads, replaces and deletes its credential.
 *
 * <p>The records are files of a {@link PrivateRecordFolder}: {@code lock-<digest>.lck}, {@code index-<digest>.json} (which names the registered client) and
 * {@code token-<digest>.json} (the credential of that client). A digest is the SHA-256 of the identity (for a token: and of the client id), its parts separated by a zero
 * character.
 */
public final class TokenCache {

    private static final String TOKEN_PREFIX = "token-";
    private static final String JSON_SUFFIX = ".json";

    private final PrivateRecordFolder folder;
    private final JsonMapper json;
    private final Duration lockWait;
    private final int maxRecordBytes;

    /**
     * A cache in a folder.
     *
     * @param folder the private folder of the records
     * @param json writes and reads the records; their member names, order and nulls do not depend on its configuration
     * @param lockWait how long {@link #lock} waits for another holder; a holder may keep the lock through a whole sign-in in a browser
     * @param maxRecordBytes the most bytes of a record that is read
     * @throws IllegalArgumentException when {@code lockWait} is not positive or {@code maxRecordBytes} is less than one
     */
    public TokenCache(PrivateRecordFolder folder, JsonMapper json, Duration lockWait, int maxRecordBytes) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.json = Objects.requireNonNull(json, "json");
        this.lockWait = Objects.requireNonNull(lockWait, "lockWait");
        if (lockWait.isNegative() || lockWait.isZero()) {
            throw new IllegalArgumentException("lockWait must be positive");
        }
        if (maxRecordBytes < 1) {
            throw new IllegalArgumentException("maxRecordBytes must be positive");
        }
        this.maxRecordBytes = maxRecordBytes;
    }

    /**
     * Returns the folder of the records, for a message that tells a person where the cache lives.
     *
     * @return the folder
     */
    public Path directory() {
        return folder.directory();
    }

    /**
     * Locks an identity until its credential has been read, refreshed or replaced.
     *
     * @param requestedResource the address that the caller asked for
     * @param resource the resource as its metadata names it
     * @param issuer the authorization server
     * @return the held lock
     * @throws IOException when no safe folder can be had or the wait for the lock does not end in time
     */
    public Locked lock(String requestedResource, String resource, String issuer) throws IOException {
        Identity identity = new Identity(requestedResource, resource, issuer);
        return new Locked(identity, folder.lock("lock-" + Digests.sha256Hex(identity.joined()) + ".lck", lockWait));
    }

    private record Identity(String requestedResource, String resource, String issuer) {
        private Identity {
            Objects.requireNonNull(requestedResource, "requestedResource");
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(issuer, "issuer");
        }

        String joined() {
            return requestedResource + "\u0000" + resource + "\u0000" + issuer;
        }
    }

    /**
     * A credential. Its text form names no value, so that no secret ends up in a log or a failure.
     *
     * @param requestedResource the address that the caller asked for
     * @param resource the resource as its metadata names it
     * @param issuer the authorization server
     * @param clientId the registered client
     * @param redirectUri the redirect address the client was registered with
     * @param tokenEndpoint where the tokens came from
     * @param accessToken the access token
     * @param refreshToken the refresh token, or null when none was given
     * @param expiresAtEpochMillis when the access token ends, or null when the server did not say
     */
    public record Entry(String requestedResource, String resource, String issuer, String clientId, String redirectUri, String tokenEndpoint, String accessToken,
            @Nullable String refreshToken, @Nullable Long expiresAtEpochMillis) {

        @Override
        public String toString() {
            return "TokenCache.Entry[redacted]";
        }
    }

    /** A credential as its file holds it: a damaged file can miss any member. Its text form names no value either. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"requested_resource", "resource", "issuer", "client_id", "redirect_uri", "token_endpoint", "access_token", "refresh_token",
        "expires_at_epoch_millis"})
    private record StoredEntry(@JsonProperty("requested_resource") @Nullable String requestedResource, @JsonProperty("resource") @Nullable String resource,
            @JsonProperty("issuer") @Nullable String issuer, @JsonProperty("client_id") @Nullable String clientId,
            @JsonProperty("redirect_uri") @Nullable String redirectUri, @JsonProperty("token_endpoint") @Nullable String tokenEndpoint,
            @JsonProperty("access_token") @Nullable String accessToken, @JsonProperty("refresh_token") @Nullable String refreshToken,
            @JsonProperty("expires_at_epoch_millis") @Nullable Long expiresAtEpochMillis) {

        boolean belongsTo(Identity identity) {
            return identity.requestedResource().equals(requestedResource) && identity.resource().equals(resource) && identity.issuer().equals(issuer);
        }

        @Override
        public String toString() {
            return "TokenCache.StoredEntry[redacted]";
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    private record Index(@JsonProperty("client_id") @Nullable String clientId) {
    }

    /** The credential of one identity, while its lock is held. */
    public final class Locked implements AutoCloseable {

        private final Identity identity;
        private final PrivateRecordFolder.Locked records;

        private Locked(Identity identity, PrivateRecordFolder.Locked records) {
            this.identity = identity;
            this.records = records;
        }

        /**
         * Returns the cached credential.
         *
         * @return the credential, or empty when there is none or its records are damaged, of another identity or registration, or miss a value
         * @throws IOException when a record is not private, is too large or cannot be read
         */
        public Optional<Entry> read() throws IOException {
            String clientId = registeredClient();
            if (clientId == null) {
                return Optional.empty();
            }
            StoredEntry stored = readEntry(entryName(clientId));
            if (stored == null || !stored.belongsTo(identity) || !clientId.equals(stored.clientId())) {
                return Optional.empty();
            }
            String redirectUri = stored.redirectUri();
            String tokenEndpoint = stored.tokenEndpoint();
            String accessToken = stored.accessToken();
            if (blank(redirectUri) || blank(tokenEndpoint) || blank(accessToken)) {
                return Optional.empty();
            }
            return Optional.of(new Entry(identity.requestedResource(), identity.resource(), identity.issuer(), clientId, redirectUri, tokenEndpoint, accessToken,
                    stored.refreshToken(), stored.expiresAtEpochMillis()));
        }

        /**
         * Replaces the cached credential; the record of another client that was cached before is deleted.
         *
         * @param entry the credential, of the identity of this lock
         * @throws IOException when the credential is of another identity or misses a value, or a record cannot be written
         */
        public void write(Entry entry) throws IOException {
            if (!identity.requestedResource().equals(entry.requestedResource()) || !identity.resource().equals(entry.resource())
                    || !identity.issuer().equals(entry.issuer()) || entry.clientId().isBlank() || entry.redirectUri().isBlank() || entry.tokenEndpoint().isBlank()
                    || entry.accessToken().isBlank()) {
                throw new IOException("OAuth cache record does not match its identity");
            }
            String previousClientId = registeredClient();
            store(entryName(entry.clientId()), new StoredEntry(entry.requestedResource(), entry.resource(), entry.issuer(), entry.clientId(), entry.redirectUri(),
                    entry.tokenEndpoint(), entry.accessToken(), entry.refreshToken(), entry.expiresAtEpochMillis()), "record");
            store(indexName(), new Index(entry.clientId()), "index");
            if (previousClientId != null && !previousClientId.equals(entry.clientId())) {
                records.delete(entryName(previousClientId));
            }
        }

        /**
         * Deletes the cached credential. When the index does not say which client it is, every credential record of this identity is deleted, so that no refresh token of it stays.
         *
         * @throws IOException when a record is not private or cannot be read or deleted
         */
        public void invalidate() throws IOException {
            if (records.read(indexName(), maxRecordBytes).isEmpty()) {
                return;
            }
            String clientId = registeredClient();
            if (clientId != null) {
                records.delete(entryName(clientId));
            } else {
                for (String name : records.names()) {
                    if (name.startsWith(TOKEN_PREFIX) && name.endsWith(JSON_SUFFIX)) {
                        StoredEntry stored = readEntry(name);
                        if (stored != null && stored.belongsTo(identity)) {
                            records.delete(name);
                        }
                    }
                }
            }
            records.delete(indexName());
        }

        @Override
        public void close() throws IOException {
            records.close();
        }

        /** The client that the index names, or null when there is no index or it names none. */
        private @Nullable String registeredClient() throws IOException {
            Optional<byte[]> bytes = records.read(indexName(), maxRecordBytes);
            if (bytes.isEmpty()) {
                return null;
            }
            try {
                return namedClient(json.readerFor(Index.class).readValue(bytes.get()));
            } catch (JacksonException damaged) {
                return null;
            } finally {
                Arrays.fill(bytes.get(), (byte) 0);
            }
        }

        /** The JSON text null is read as no index at all. */
        private @Nullable String namedClient(@Nullable Index index) {
            return index == null || blank(index.clientId()) ? null : index.clientId();
        }

        private @Nullable StoredEntry readEntry(String name) throws IOException {
            Optional<byte[]> bytes = records.read(name, maxRecordBytes);
            if (bytes.isEmpty()) {
                return null;
            }
            try {
                return json.readerFor(StoredEntry.class).readValue(bytes.get());
            } catch (JacksonException damaged) {
                return null;
            } finally {
                Arrays.fill(bytes.get(), (byte) 0);
            }
        }

        private void store(String name, Object record, String what) throws IOException {
            byte[] content;
            try {
                content = json.writeValueAsBytes(record);
            } catch (JacksonException invalid) {
                throw new IOException("OAuth cache " + what + " could not be serialized", invalid);
            }
            try {
                records.write(name, content);
            } finally {
                Arrays.fill(content, (byte) 0);
            }
        }

        private String indexName() {
            return "index-" + Digests.sha256Hex(identity.joined()) + JSON_SUFFIX;
        }

        private String entryName(String clientId) {
            return TOKEN_PREFIX + Digests.sha256Hex(identity.joined() + "\u0000" + clientId) + JSON_SUFFIX;
        }
    }

    private static boolean blank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}
