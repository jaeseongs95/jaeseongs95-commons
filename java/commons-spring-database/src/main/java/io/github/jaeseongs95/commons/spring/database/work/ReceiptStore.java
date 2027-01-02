// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Where the receipts of {@link IdempotentCalls} are kept: one for each author and key. Every method joins the transaction of its caller.
 * {@code store.ReceiptRows} keeps them in a table of the application.
 */
public interface ReceiptStore {
    /**
     * A request as its receipt names it. A request sent again is the same request when all five are equal.
     *
     * @param author who made the call
     * @param key the key of the call, unique for its author
     * @param operation what the call does
     * @param digest the digest of what the call carries
     * @param channel the way the call came
     */
    record Call(String author, String key, String operation, String digest, String channel) {
        /** Refuses a missing part. */
        public Call {
            Objects.requireNonNull(author, "author");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(digest, "digest");
            Objects.requireNonNull(channel, "channel");
        }
    }

    /**
     * A stored receipt.
     *
     * @param call the request that reserved it
     * @param response the response, null until the call finished
     */
    record Receipt(Call call, @Nullable String response) {
        /** Refuses a missing call. */
        public Receipt {
            Objects.requireNonNull(call, "call");
        }
    }

    /**
     * A reserved receipt and its response, for {@link ReceiptStore#finishAll}.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     */
    record Finished(String author, String key, String response) {
    }

    /**
     * The receipt of the author and key. A store that compares without case may answer another spelling; {@link IdempotentCalls} compares.
     *
     * @param author who made the call
     * @param key the key of the call
     * @return the receipt, or empty when there is none
     */
    Optional<Receipt> find(String author, String key);

    /**
     * Keeps a receipt without a response unless the author has one under the key. A reservation by a transaction still open is waited for, and the transaction stays usable
     * whatever the answer.
     *
     * @param call the request
     * @return {@code true} when this call reserved it
     */
    boolean reserve(Call call);

    /**
     * Writes the response of a reserved receipt, once.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     * @return {@code false} when there is no such receipt or it has a response
     */
    boolean finish(String author, String key, String response);

    /**
     * {@link #finish} of many receipts. A store that can send them together replaces this one-by-one form.
     *
     * @param items the receipts
     * @return the position of the first item that was not finished, or -1 when all were
     */
    default int finishAll(List<Finished> items) {
        for (int i = 0; i < items.size(); i++) {
            Finished item = items.get(i);
            if (!finish(item.author(), item.key(), item.response())) {
                return i;
            }
        }
        return -1;
    }
}
