// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

/** The errors of the application that {@link IdempotentCalls} throws. Each method answers the exception; it does not throw it. */
public interface ReceiptRefusals {
    /**
     * The key of the author belongs to another request.
     *
     * @param call the refused request
     * @return the exception to throw
     */
    RuntimeException conflict(ReceiptStore.Call call);

    /**
     * The store holds a key of the author that it counts as this one and that is spelled otherwise.
     *
     * @param call the refused request
     * @return the exception to throw
     */
    RuntimeException duplicateKey(ReceiptStore.Call call);

    /**
     * A committed receipt of this request has no response: the store is damaged.
     *
     * @param call the request
     * @return the exception to throw
     */
    RuntimeException incomplete(ReceiptStore.Call call);

    /**
     * A response could not be written because there is no receipt or it has a response already.
     *
     * @param author who made the call
     * @param key the key of the call
     * @return the exception to throw
     */
    RuntimeException unfinished(String author, String key);
}
