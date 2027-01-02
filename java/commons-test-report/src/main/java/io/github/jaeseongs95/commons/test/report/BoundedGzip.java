// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;

/**
 * Opens a file that may be compressed with gzip, told by its first two bytes: it refuses a file whose content is larger than
 * {@link ReportLimits#maxExpandedBytes()}, compressed or not (a gzip bomb stops at the limit, it is never expanded whole), and a compressed file that is damaged, at its
 * start or further on.
 */
public final class BoundedGzip {

    private static final int BUFFER_BYTES = 8192;

    private BoundedGzip() {
    }

    /**
     * The content of a file within the limits.
     *
     * @param raw the bytes of the file as stored or sent; closing the content closes it
     * @param size how many bytes {@code raw} holds; more bytes than this are refused
     * @param limits what the content may cost
     * @return the content, which supports {@code mark}; reading it throws a {@link ReportFormatException} when a limit is passed or the compression is damaged
     * @throws ReportFormatException when {@code size} is out of range or the start of the compression is damaged
     * @throws IOException when the stream fails
     */
    public static InputStream open(InputStream raw, long size, ReportLimits limits) throws IOException {
        if (size < 0 || size > limits.maxExpandedBytes()) {
            throw new ReportFormatException(Problem.TOO_LARGE, 0);
        }
        BufferedInputStream stored = new BufferedInputStream(new Capped(raw, size, Problem.TOO_LARGE), BUFFER_BYTES);
        stored.mark(2);
        boolean gzip = stored.read() == 0x1f && stored.read() == 0x8b;
        stored.reset();
        if (!gzip) {
            return stored;
        }
        try {
            return new BufferedInputStream(new Capped(new Intact(new GZIPInputStream(stored)), limits.maxExpandedBytes(), Problem.EXPANDS_TOO_MUCH), BUFFER_BYTES);
        } catch (ZipException | EOFException damaged) {
            throw damaged();
        }
    }

    private static ReportFormatException damaged() {
        return new ReportFormatException(Problem.UNKNOWN_SYNTAX, 0);
    }

    /** A stream of expanded bytes that refuses the file when its compression turns out to be damaged or cut off. */
    private static final class Intact extends FilterInputStream {

        Intact(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            try {
                return super.read();
            } catch (ZipException | EOFException damaged) {
                throw damaged();
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            try {
                return super.read(buffer, offset, length);
            } catch (ZipException | EOFException damaged) {
                throw damaged();
            }
        }

        @Override
        public long skip(long n) throws IOException {
            try {
                return super.skip(n);
            } catch (ZipException | EOFException damaged) {
                throw damaged();
            }
        }
    }

    /** A stream that refuses to give more than {@code limit} bytes. */
    private static final class Capped extends FilterInputStream {

        private final long limit;
        private final Problem problem;
        private long count;

        Capped(InputStream in, long limit, Problem problem) {
            super(in);
            this.limit = limit;
            this.problem = problem;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                counted(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            if (n > 0) {
                counted(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            long skipped = super.skip(n);
            counted(skipped);
            return skipped;
        }

        private void counted(long n) {
            count += n;
            if (count > limit) {
                throw new ReportFormatException(problem, 0);
            }
        }
    }
}
