// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import io.github.jaeseongs95.commons.base.Utf8Lines;
import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import org.jspecify.annotations.Nullable;

/**
 * Reads an lcov tracefile (Istanbul, c8, Vitest, gcov): the measured lines ({@code DA}) and branches ({@code BRDA}) of each source file ({@code SF} to
 * {@code end_of_record}). Its sums ({@code LF}, {@code LH}, {@code BRF}, {@code BRH}) are counted anew, and the other records are passed over.
 */
final class LcovReader {

    /** The most a line can be given: the content as a whole is bounded, a line of it is not. */
    private static final int NO_LINE_LIMIT = Integer.MAX_VALUE - 9;

    private static final Pattern RECORD = Pattern.compile("[A-Z][A-Z0-9]*:.*");
    private static final String END = "end_of_record";

    private LcovReader() {
    }

    static void read(InputStream content, UnaryOperator<String> place, CoverageReports into) throws IOException {
        Utf8Lines lines = new Utf8Lines(content, NO_LINE_LIMIT);
        String file = null;
        boolean any = false;
        for (String text = next(lines); text != null; text = next(lines)) {
            String record = text.strip();
            if (record.isEmpty() || record.startsWith("#")) {
                continue;
            }
            if (!END.equals(record) && !RECORD.matcher(record).matches()) {
                throw new ReportFormatException(any ? Problem.BAD_COVERAGE : Problem.NOT_COVERAGE, lines.number());
            }
            any = true;
            if (END.equals(record)) {
                requireFile(file, lines);
                file = null;
            } else if (record.startsWith("SF:")) {
                if (file != null) {
                    throw bad(lines);
                }
                file = "lcov:" + place.apply(record.substring(3).replace('\\', '/'));
            } else if (record.startsWith("DA:")) {
                String[] fields = record.substring(3).split(",", -1);
                if (fields.length < 2) {
                    throw bad(lines);
                }
                into.line(requireFile(file, lines), lineNumber(fields[0], lines), count(fields[1], lines) > 0);
            } else if (record.startsWith("BRDA:")) {
                branch(requireFile(file, lines), record.substring(5), lines, into);
            }
        }
        if (!any) {
            throw new ReportFormatException(Problem.NOT_COVERAGE, 1);
        }
        if (file != null) {
            // the file was cut off: its last record has no end
            throw bad(lines);
        }
    }

    private static @Nullable String next(Utf8Lines lines) throws IOException {
        try {
            return lines.next();
        } catch (Utf8Lines.LineRefusedException refused) {
            throw new ReportFormatException(refused.reason() == Utf8Lines.Reason.TOO_LONG ? Problem.TOO_LARGE : Problem.BAD_ENCODING, refused.line());
        }
    }

    /** {@code <line>,<block>,<branch>,<taken>}: the name of a branch may hold commas, and {@code -} says that its block never ran. */
    private static void branch(String file, String fields, Utf8Lines lines, CoverageReports into) {
        int afterLine = fields.indexOf(',');
        int beforeTaken = fields.lastIndexOf(',');
        if (afterLine < 0 || beforeTaken <= afterLine) {
            throw bad(lines);
        }
        String taken = fields.substring(beforeTaken + 1);
        into.branch(file, lineNumber(fields.substring(0, afterLine), lines), fields.substring(afterLine + 1, beforeTaken),
                !"-".equals(taken) && count(taken, lines) > 0);
    }

    private static String requireFile(@Nullable String file, Utf8Lines lines) {
        if (file == null) {
            throw bad(lines);
        }
        return file;
    }

    private static int lineNumber(String text, Utf8Lines lines) {
        long number = count(text, lines);
        if (number < 1 || number > Integer.MAX_VALUE) {
            throw bad(lines);
        }
        return (int) number;
    }

    private static long count(String text, Utf8Lines lines) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException noNumber) {
            throw bad(lines);
        }
    }

    private static ReportFormatException bad(Utf8Lines lines) {
        return new ReportFormatException(Problem.BAD_COVERAGE, lines.number());
    }
}
