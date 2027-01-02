// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.Serial;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * A file was refused: the problem, the line (0 when the file as a whole is refused) and, for a problem of one field, the name of the field. The exception carries no cause
 * and no text of the file, so neither its message nor a log line of it shows what the file holds.
 */
public final class ReportFormatException extends RuntimeException {

    /** Why a file was refused. */
    public enum Problem {
        /** The file is larger than {@link ReportLimits#maxExpandedBytes()}. */
        TOO_LARGE,
        /** The compressed file expands past {@link ReportLimits#maxExpandedBytes()}. */
        EXPANDS_TOO_MUCH,
        /** The file is of no format that is read, or its compression is damaged. */
        UNKNOWN_SYNTAX,
        /** The XML declares a document type where none is read. */
        DOCTYPE,
        /** The XML is not well formed. */
        MALFORMED_XML,
        /** The XML nests deeper than {@link ReportLimits#maxXmlDepth()}. */
        TOO_DEEP,
        /** The root element is neither {@code testsuites} nor {@code testsuite}. */
        NOT_JUNIT,
        /** The bytes are not UTF-8. */
        BAD_ENCODING,
        /** A test case lacks a field or has one of the wrong form. */
        BAD_FIELD,
        /** A text that should be the number of a test case is not of its form, or is given twice. */
        BAD_KEY,
        /** The file is none of the coverage reports that are read: JaCoCo XML, Cobertura XML or lcov. */
        NOT_COVERAGE,
        /** A line of a coverage report does not say what its format has there. */
        BAD_COVERAGE,
        /** The coverage reports measure no line. */
        NO_LINES
    }

    @Serial
    private static final long serialVersionUID = 1L;

    private final Problem problem;
    private final long line;
    private final @Nullable String field;

    /**
     * A refusal without a field.
     *
     * @param problem why
     * @param line the line, 0 for the file as a whole
     */
    public ReportFormatException(Problem problem, long line) {
        this(problem, line, null);
    }

    /**
     * A refusal.
     *
     * @param problem why
     * @param line the line, 0 for the file as a whole
     * @param field the name of a field of the format as the program knows it, never a name read from the file, or {@code null}
     */
    public ReportFormatException(Problem problem, long line, @Nullable String field) {
        super(problem + " at line " + line + (field == null ? "" : " (" + field + ")"), null, false, false);
        this.problem = problem;
        this.line = line;
        this.field = field;
    }

    /**
     * Why the file was refused.
     *
     * @return the problem
     */
    public Problem problem() {
        return problem;
    }

    /**
     * The line of the refusal.
     *
     * @return the line, 0 for the file as a whole
     */
    public long line() {
        return line;
    }

    /**
     * The field of the refusal.
     *
     * @return the name, empty when the problem is of no field
     */
    public Optional<String> field() {
        return Optional.ofNullable(field);
    }
}
