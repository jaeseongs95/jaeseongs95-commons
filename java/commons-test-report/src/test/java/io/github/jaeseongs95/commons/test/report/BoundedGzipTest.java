// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import static io.github.jaeseongs95.commons.test.report.Reports.gzip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class BoundedGzipTest {

    private static ReportLimits limits(long bytes) {
        return new ReportLimits(bytes, 32, 16);
    }

    /** Opens the file and reads it to its end. */
    private static byte[] read(byte[] file, ReportLimits limits) throws IOException {
        try (InputStream content = BoundedGzip.open(new ByteArrayInputStream(file), file.length, limits)) {
            return content.readAllBytes();
        }
    }

    private static void assertRefused(ThrowingCallable reading, Problem problem) {
        assertThatThrownBy(reading).isInstanceOfSatisfying(ReportFormatException.class, e -> assertThat(e.problem()).isEqualTo(problem));
    }

    // TODO-CASE a plain and a compressed file within the limit read as their content, which can be marked
    @Test
    void readsPlainAndCompressedFiles() throws IOException {
        byte[] plain = "<testsuite/>".getBytes(StandardCharsets.UTF_8);

        assertThat(read(plain, Reports.LIMITS)).isEqualTo(plain);
        assertThat(read(gzip(plain), Reports.LIMITS)).isEqualTo(plain);
        assertThat(read(new byte[] {0x1f, 0x00}, Reports.LIMITS)).as("one byte of the mark of gzip is not gzip").containsExactly(0x1f, 0x00);
        byte[] packed = gzip(plain);
        try (InputStream content = BoundedGzip.open(new ByteArrayInputStream(packed), packed.length, Reports.LIMITS)) {
            assertThat(content.markSupported()).isTrue();
            assertThat(content.read()).isEqualTo('<');
            assertThat(content.skip(2)).isEqualTo(2L);
            assertThat(content.readAllBytes()).hasSize(plain.length - 3);
        }
    }

    // TODO-CASE a gzip bomb stops at the limit of its expanded size, and only the expanded size bounds a compressed file
    @Test
    void onlyTheExpandedSizeBoundsAGzipFile() throws IOException {
        byte[] expanded = new byte[2 * 1024 * 1024];
        byte[] packed = gzip(expanded);
        assertThat(packed.length * 500L).as("far past any ratio of a usual report").isLessThan(expanded.length);

        assertThat(read(packed, limits(expanded.length))).hasSize(expanded.length);
        assertRefused(() -> read(packed, limits(expanded.length - 1L)), Problem.EXPANDS_TOO_MUCH);
        assertRefused(() -> {
            try (InputStream content = BoundedGzip.open(new ByteArrayInputStream(packed), packed.length, limits(64 * 1024))) {
                content.transferTo(OutputStream.nullOutputStream());
            }
        }, Problem.EXPANDS_TOO_MUCH);
    }

    // TODO-CASE a file larger than the limit, a size below zero and a file that holds more than its size are refused
    @Test
    void aLargerFileIsRefused() {
        byte[] plain = "<testsuite/>".getBytes(StandardCharsets.UTF_8);

        assertRefused(() -> BoundedGzip.open(InputStream.nullInputStream(), 11, limits(10)), Problem.TOO_LARGE);
        assertRefused(() -> BoundedGzip.open(InputStream.nullInputStream(), -1, Reports.LIMITS), Problem.TOO_LARGE);
        assertRefused(() -> BoundedGzip.open(new ByteArrayInputStream(plain), plain.length - 5, Reports.LIMITS).readAllBytes(), Problem.TOO_LARGE);
    }

    // TODO-CASE a compressed file that is damaged at its start, cut off or damaged further on is refused as unreadable, also under the XML reader
    @Test
    void aDamagedGzipFileIsRefused() {
        byte[] content = ("<testsuite>" + "<testcase name=\"t\"/>".repeat(10_000) + "</testsuite>").getBytes(StandardCharsets.UTF_8);
        byte[] packed = gzip(content);
        byte[] cut = Arrays.copyOf(packed, packed.length / 2);
        byte[] wrongSum = packed.clone();
        wrongSum[wrongSum.length - 8] ^= 1;

        assertRefused(() -> read(new byte[] {0x1f, (byte) 0x8b, 0x00, 0x00}, Reports.LIMITS), Problem.UNKNOWN_SYNTAX);
        for (byte[] damaged : List.of(cut, wrongSum)) {
            assertRefused(() -> read(damaged, Reports.LIMITS), Problem.UNKNOWN_SYNTAX);
            assertRefused(() -> {
                try (InputStream opened = BoundedGzip.open(new ByteArrayInputStream(damaged), damaged.length, Reports.LIMITS)) {
                    JUnitXmlReader.read(opened, new JUnitOptions("case_id", _ -> true, raw -> raw, Reports.LIMITS), _ -> { });
                }
            }, Problem.UNKNOWN_SYNTAX);
        }
    }

    // TODO-CASE limits that are not positive are refused
    @Test
    void limitsArePositive() {
        assertThatThrownBy(() -> new ReportLimits(0, 32, 16)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReportLimits(1, 0, 16)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReportLimits(1, 32, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
