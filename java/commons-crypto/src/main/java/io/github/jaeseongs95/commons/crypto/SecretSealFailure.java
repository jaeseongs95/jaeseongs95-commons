// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** Why a {@link SecretSealer} failed to seal or open a secret value. */
public enum SecretSealFailure {
    /** The sealing key file is missing on open, could not be created or read, has an invalid size, or the cipher could not be initialized. */
    SECRET_KEY_UNAVAILABLE,
    /** The sealed token is malformed, uses an unknown format or IV length, or failed authentication under the given key, name and additional data. */
    SECRET_UNREADABLE
}
