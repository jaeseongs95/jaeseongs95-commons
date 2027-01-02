// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.Serial;

/** A sign-in that did not give an access token. The message names the kind only: no address and no token. */
public final class OAuthLoginException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** What failed. */
    public enum Kind {
        /** The metadata of the resource or of its authorization server cannot be used. */
        METADATA_FAILED,
        /** The sign-in in the browser or a token request did not complete. */
        FAILED
    }

    private final Kind kind;

    OAuthLoginException(Kind kind) {
        super(kind == Kind.METADATA_FAILED ? "the OAuth metadata of the server cannot be used" : "the OAuth sign-in did not complete");
        this.kind = kind;
    }

    /**
     * Returns what failed.
     *
     * @return the kind
     */
    public Kind kind() {
        return kind;
    }
}
