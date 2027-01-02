// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.io.Serial;

import org.jspecify.annotations.Nullable;

/** A download that {@link BoundedDownloader} refused or that failed. The message never carries the URL. */
public final class DownloadException extends IOException {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final int NO_STATUS = -1;

    /** Why the download failed. */
    private final Reason reason;
    /** The HTTP status, or -1. */
    private final int status;

    /** Why a download failed. */
    public enum Reason {
        /** The URL or a redirect target is not an absolute hierarchical URI. */
        INVALID_URL,
        /** The scheme is not allowed. */
        DISALLOWED_SCHEME,
        /** The URL holds user information. */
        USER_INFO_FORBIDDEN,
        /** The port is not allowed. */
        DISALLOWED_PORT,
        /** The host is not on the allow list. */
        DISALLOWED_HOST,
        /** A redirect has no single, non-blank {@code Location}. */
        MISSING_LOCATION,
        /** More redirects than the policy allows. */
        TOO_MANY_REDIRECTS,
        /** The status is neither 200 nor a redirect. */
        HTTP_STATUS,
        /** {@code Content-Length} is not one number. */
        INVALID_CONTENT_LENGTH,
        /** The body is larger than the limit. */
        SIZE_LIMIT_EXCEEDED,
        /** The download did not end in its total time, or nothing arrived for its idle time. */
        TIMEOUT,
        /** The exchange failed. */
        NETWORK_ERROR,
        /** The thread was interrupted. */
        INTERRUPTED
    }

    DownloadException(Reason reason, String message) {
        this(reason, NO_STATUS, message, null);
    }

    DownloadException(Reason reason, String message, Throwable cause) {
        this(reason, NO_STATUS, message, cause);
    }

    DownloadException(Reason reason, int status, String message) {
        this(reason, status, message, null);
    }

    private DownloadException(Reason reason, int status, String message, @Nullable Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.status = status;
    }

    /**
     * Why the download failed.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * The HTTP status of a {@link Reason#HTTP_STATUS} or {@link Reason#TOO_MANY_REDIRECTS} failure.
     *
     * @return the status, or -1
     */
    public int status() {
        return status;
    }
}
