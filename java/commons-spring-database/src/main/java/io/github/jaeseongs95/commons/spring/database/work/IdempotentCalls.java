// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Call;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Finished;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore.Receipt;

/**
 * Calls that write at most once under their key. It has no transaction of its own: every method runs in the transaction of the write, so a failed write rolls its receipt back with
 * everything else. The receipt of the author and key is read first: a committed receipt of the same request answers with its stored response, one of another request is refused.
 * Without one the receipt is reserved. A second call at the very same moment waits in that reservation until the first one ends: when the first commits, the reservation is skipped
 * and its receipt answers the second; when it rolls back, the second reserves and writes. This needs READ COMMITTED: the statement after a skipped reservation has to see the
 * receipt that committed meanwhile. Authors and keys are compared exactly, whatever the store does.
 */
public final class IdempotentCalls {
    private final ReceiptStore store;
    private final ResponseFormat format;
    private final ReceiptRefusals refusals;

    /**
     * What {@link #reserve} found.
     *
     * @param <R> type of the response
     */
    public sealed interface Reservation<R> {
        /**
         * The key is the caller's: it writes and then finishes the receipt.
         *
         * @param <R> type of the response
         */
        record Reserved<R>() implements Reservation<R> {
        }

        /**
         * The same request was answered before.
         *
         * @param <R> type of the response
         * @param response the stored response
         */
        record Replayed<R>(R response) implements Reservation<R> {
        }
    }

    /**
     * A response of a reserved receipt, for {@link IdempotentCalls#finishAll}.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     */
    public record Done(String author, String key, Object response) {
    }

    /**
     * Creates the procedure over a store.
     *
     * @param store where the receipts are kept
     * @param format how responses are written and read
     * @param refusals the errors to throw
     */
    public IdempotentCalls(ReceiptStore store, ResponseFormat format, ReceiptRefusals refusals) {
        this.store = Objects.requireNonNull(store, "store");
        this.format = Objects.requireNonNull(format, "format");
        this.refusals = Objects.requireNonNull(refusals, "refusals");
    }

    /**
     * The receipt of exactly this author and key, to be looked at and then handed to {@link #reserve(Call, Class, Optional)} without a second read.
     *
     * @param author who made the call
     * @param key the key of the call
     * @return the receipt, or empty when there is none
     */
    public Optional<Receipt> find(String author, String key) {
        return store.find(author, key).filter(receipt -> receipt.call().author().equals(author) && receipt.call().key().equals(key));
    }

    /**
     * Reserves the key of the call, or answers the stored response of the same request.
     *
     * @param <R> type of the response
     * @param call the request
     * @param type the class of the response
     * @return {@link Reservation.Reserved} when the caller writes, {@link Reservation.Replayed} when the request was answered before
     * @throws RuntimeException what {@link ReceiptRefusals} answers: a conflict, a duplicate key or an incomplete receipt
     */
    public <R> Reservation<R> reserve(Call call, Class<R> type) {
        return reserve(call, type, find(call.author(), call.key()));
    }

    /**
     * {@link #reserve(Call, Class)} with the answer of a {@link #find} made earlier in the same transaction.
     *
     * @param <R> type of the response
     * @param call the request
     * @param type the class of the response
     * @param found what {@link #find} answered for the author and key of the call
     * @return as {@link #reserve(Call, Class)}
     * @throws RuntimeException as {@link #reserve(Call, Class)}
     */
    public <R> Reservation<R> reserve(Call call, Class<R> type, Optional<Receipt> found) {
        if (found.isPresent()) {
            return new Reservation.Replayed<>(stored(found.get(), call, type));
        }
        if (store.reserve(call)) {
            return new Reservation.Reserved<>();
        }
        Receipt winner = find(call.author(), call.key()).orElseThrow(() -> refusals.duplicateKey(call));
        return new Reservation.Replayed<>(stored(winner, call, type));
    }

    /**
     * Runs {@code write} once for the key and stores what it answers: the same request sent again answers the stored response and writes nothing.
     *
     * @param <R> type of the response
     * @param call the request
     * @param type the class of the response
     * @param write the work of the call
     * @return the response of this call or of the first one
     * @throws RuntimeException as {@link #reserve(Call, Class)}, and what {@code write} throws
     */
    public <R> R once(Call call, Class<R> type, Supplier<R> write) {
        return switch (reserve(call, type)) {
            case Reservation.Replayed<R> replayed -> replayed.response();
            case Reservation.Reserved<R> _ -> {
                R response = write.get();
                finish(call.author(), call.key(), response);
                yield response;
            }
        };
    }

    /**
     * The stored response of a receipt that is of {@code operation} and finished. Nothing is reserved and the rest of the request is not compared.
     *
     * @param <R> type of the response
     * @param found what {@link #find} answered
     * @param operation the operation the receipt has to be of
     * @param type the class of the response
     * @return the response, or empty when there is no such finished receipt
     */
    public <R> Optional<R> answered(Optional<Receipt> found, String operation, Class<R> type) {
        Objects.requireNonNull(operation, "operation");
        return found.filter(receipt -> receipt.call().operation().equals(operation)).map(Receipt::response).map(text -> format.read(text, type));
    }

    /**
     * Writes the response of the call that reserved the key, before its transaction commits.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     * @throws RuntimeException what {@link ReceiptRefusals#unfinished} answers
     */
    public void finish(String author, String key, Object response) {
        if (!store.finish(author, key, format.write(response))) {
            throw refusals.unfinished(author, key);
        }
    }

    /**
     * {@link #finish} of many receipts, as the store sends them.
     *
     * @param items the responses
     * @throws RuntimeException what {@link ReceiptRefusals#unfinished} answers for the first receipt that was not finished
     */
    public void finishAll(List<Done> items) {
        if (items.isEmpty()) {
            return;
        }
        int failed = store.finishAll(items.stream().map(item -> new Finished(item.author(), item.key(), format.write(item.response()))).toList());
        if (failed >= 0) {
            throw refusals.unfinished(items.get(failed).author(), items.get(failed).key());
        }
    }

    private <R> R stored(Receipt receipt, Call call, Class<R> type) {
        if (!receipt.call().equals(call)) {
            throw refusals.conflict(call);
        }
        String response = receipt.response();
        if (response == null) {
            throw refusals.incomplete(call);
        }
        return format.read(response, type);
    }
}
