// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** Why a segment of an encrypted file ({@link SegmentCipher}, {@link SegmentFiles}) could not be made or read. */
public enum SegmentFailure {
    /** The file is not what was written: missing, cut short, a damaged length or a segment that does not open under its place. */
    CORRUPTED,
    /** The cipher could not be set up or could not encrypt (a key of a wrong size, a missing algorithm). */
    CIPHER_FAILED
}
