// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.net.ConnectException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import javax.net.ssl.SSLHandshakeException;

import org.jspecify.annotations.Nullable;

/** What a failed request says about whether the server got it. */
public final class SendFailures {

    private SendFailures() {
    }

    /**
     * Whether the request surely never reached the server: the connection was refused or the TLS handshake failed, somewhere in the chain of causes. Any other failure may have come
     * after the server carried the request out.
     *
     * @param failure the failure of the request
     * @return {@code true} when nothing was sent
     */
    public static boolean notSent(@Nullable Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof SSLHandshakeException) {
                return true;
            }
        }
        return false;
    }
}
