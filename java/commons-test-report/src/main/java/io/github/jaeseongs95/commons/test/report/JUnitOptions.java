// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * What the caller decides about the reading of JUnit XML.
 *
 * @param caseIdProperty the name of the property of a {@code testcase} that holds the numbers of the cases it checks, separated by commas
 * @param validCaseId whether a text, its edges stripped, is the number of a case; a text that is none is refused
 * @param message what is kept of what a case says, such as {@link ResultMessage#of} with a mask; {@code null} keeps nothing of it
 * @param limits what the file may cost
 */
public record JUnitOptions(String caseIdProperty, Predicate<String> validCaseId, Function<String, @Nullable String> message, ReportLimits limits) {

    /**
     * The options of a reading.
     *
     * @throws NullPointerException when a component is {@code null}
     */
    public JUnitOptions {
        Objects.requireNonNull(caseIdProperty, "caseIdProperty");
        Objects.requireNonNull(validCaseId, "validCaseId");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(limits, "limits");
    }
}
