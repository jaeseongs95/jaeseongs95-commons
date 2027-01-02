// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import java.io.Serial;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** What a {@link SegmentStore} could not do. The caller decides from {@link #reason()} what to tell; the message names no content. */
public final class SegmentStoreException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The kinds of failure. */
    public enum Reason {
        /** The stored file is not what was written: missing, cut short, a damaged length or a segment that does not open in its place. */
        CORRUPTED,
        /** Another holds the file; nothing waits for it. */
        BUSY,
        /** The tail of the file holds another chunk than the one that is appended, or is damaged. */
        CHUNK_CONFLICT,
        /** A finish found bytes after the recorded ones that are no end mark: a chunk was appended and not recorded. */
        CHUNK_MISSING,
        /** A finish found fewer plain bytes than declared; {@link #values} are the received and the declared number. */
        SHORT,
        /** A finish found more plain bytes than declared; {@link #values} are the received and the declared number. */
        SIZE_MISMATCH,
        /** A finish found another SHA-256 than the declared one. */
        HASH_MISMATCH,
        /** The disk would keep less than the margin; {@link #values} are the requested bytes, the usable bytes and the margin. */
        FULL,
        /** What stands in the storage is not of the expected kind; the cause is the refusal of the path. */
        UNSAFE,
        /** The file system failed; the cause is that failure. */
        IO
    }

    /** The kind of failure. */
    private final Reason reason;
    /** A fixed word that says what is wrong, or {@code null}. */
    private final @Nullable String detail;
    /** The numbers of the failure, empty where the reason has none. */
    private final long[] values;

    private SegmentStoreException(Reason reason, @Nullable String detail, @Nullable Throwable cause, long... values) {
        super(detail == null ? reason.name() : reason.name() + ": " + detail, cause);
        this.reason = Objects.requireNonNull(reason, "reason");
        this.detail = detail;
        this.values = values.clone();
    }

    /**
     * Returns the kind of failure.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Returns a fixed word for {@link Reason#CORRUPTED} ({@code file-missing}, {@code file-short}, {@code segment-boundary}, {@code segment-length},
     * {@code segment-short}, {@code segment-tag}, and {@code null} for other damage).
     *
     * @return the word, or {@code null}
     */
    public @Nullable String detail() {
        return detail;
    }

    /**
     * Returns the numbers of the failure, in the order that its {@link Reason} names.
     *
     * @return a copy; empty where the reason has none
     */
    public long[] values() {
        return values.clone();
    }

    static SegmentStoreException of(Reason reason, long... values) {
        return new SegmentStoreException(reason, null, null, values);
    }

    static SegmentStoreException of(Reason reason, Throwable cause) {
        return new SegmentStoreException(reason, null, cause);
    }

    static SegmentStoreException corrupted(@Nullable String detail) {
        return new SegmentStoreException(Reason.CORRUPTED, detail, null);
    }

    static SegmentStoreException corrupted(@Nullable String detail, Throwable cause) {
        return new SegmentStoreException(Reason.CORRUPTED, detail, cause);
    }
}
