// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;

/**
 * Adds up the coverage reports of a project, of several modules and languages: JaCoCo XML, the XML of coverage.py (Cobertura) and lcov, told apart by their content. A
 * line that several reports measure counts once, and it ran when it ran in one of them, so the reports of unit and integration tests of one module can be given together.
 * A file of a JaCoCo report is told by the names of its report, its groups and its package with its own name: the same file name in two modules is two files, and reports
 * of one module add up only under the same report and group names. A report names the branches of a line only in lcov; of the others the report that ran the most of them
 * counts.
 *
 * <p>Only numbers are kept: the names of the files tell the lines apart here and go nowhere. An instance is not thread-safe.
 */
public final class CoverageReports {

    /** The byte order mark of UTF-8. */
    private static final byte[] BYTE_ORDER_MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** How much white space before the first character of XML is passed over to tell its format. */
    private static final int MAX_LEADING_SPACE = 4096;

    private final Map<String, Map<Integer, Line>> files = new HashMap<>();

    /** No report yet. */
    public CoverageReports() {
    }

    /**
     * Reads one report. XML is told by a {@code <} after an optional byte order mark and at most 4096 bytes of XML white space; anything else is read as lcov.
     *
     * @param content the report, decompressed and bounded ({@link BoundedGzip#open}); it is not closed
     * @param place what a source file that an lcov report names relative to a folder it does not name is called, so that the same names of two packages stay apart
     * @param limits the limits that the content was opened with
     * @throws ReportFormatException when it is no such report or breaks its format, with the line
     * @throws IOException when the stream fails
     */
    public void add(InputStream content, UnaryOperator<String> place, ReportLimits limits) throws IOException {
        InputStream marked = content.markSupported() ? content : new BufferedInputStream(content);
        int peek = BYTE_ORDER_MARK.length + MAX_LEADING_SPACE + 1;
        marked.mark(peek);
        byte[] head = marked.readNBytes(peek);
        marked.reset();
        // XML and lcov may both begin with a byte order mark, which their readers pass over: what follows it tells them apart
        int first = Arrays.mismatch(head, BYTE_ORDER_MARK) == BYTE_ORDER_MARK.length ? BYTE_ORDER_MARK.length : 0;
        while (first < head.length && isXmlSpace(head[first])) {
            first++;
        }
        if (first < head.length && head[first] == '<') {
            CoverageXmlReader.read(marked, this, limits.maxXmlDepth());
        } else {
            LcovReader.read(marked, place, this);
        }
    }

    private static boolean isXmlSpace(byte b) {
        return b == ' ' || b == '\t' || b == '\r' || b == '\n';
    }

    /** One measured line of {@code file}; the line stands in several reports as one. */
    void line(String file, int number, boolean ran) {
        Line line = at(file, number);
        line.ran |= ran;
    }

    /** How many branches of the line there are and ran, where the report gives them no names. */
    void branches(String file, int number, long total, long ran) {
        Line line = at(file, number);
        line.branches = Math.max(line.branches, total);
        line.branchesRan = Math.max(line.branchesRan, ran);
    }

    /** One branch of the line, by its name in the report. */
    void branch(String file, int number, String name, boolean ran) {
        at(file, number).named.merge(name, ran, Boolean::logicalOr);
    }

    private Line at(String file, int number) {
        return files.computeIfAbsent(file, _ -> new HashMap<>()).computeIfAbsent(number, _ -> new Line());
    }

    /**
     * How many source files have a measured line.
     *
     * @return the number of files
     */
    public int files() {
        return files.size();
    }

    /**
     * The numbers of all reports together.
     *
     * @return the coverage
     * @throws ReportFormatException when the reports measure no line
     */
    public Coverage total() {
        long lines = 0;
        long linesRan = 0;
        long branches = 0;
        long branchesRan = 0;
        for (Map<Integer, Line> file : files.values()) {
            for (Line line : file.values()) {
                lines++;
                linesRan += line.ran ? 1 : 0;
                branches += line.total();
                branchesRan += line.covered();
            }
        }
        if (lines == 0) {
            throw new ReportFormatException(Problem.NO_LINES, 0);
        }
        return new Coverage(new Coverage.Part(lines, linesRan), new Coverage.Part(branches, branchesRan));
    }

    /** One line of a source file. */
    private static final class Line {

        private boolean ran;
        private long branches;
        private long branchesRan;
        /** The branches with a name and whether each ran. */
        private final Map<String, Boolean> named = new TreeMap<>();

        long total() {
            return Math.max(branches, named.size());
        }

        long covered() {
            return Math.max(branchesRan, named.values().stream().filter(Boolean.TRUE::equals).count());
        }
    }
}
