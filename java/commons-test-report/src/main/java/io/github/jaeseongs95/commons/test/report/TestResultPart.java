// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.util.Comparator;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.Digests;
import jakarta.validation.constraints.PositiveOrZero;
import org.jspecify.annotations.Nullable;

/**
 * One of the results that a test method gave for its case in one run: the result of one set of parameter values, in one environment. The environment ({@code variant})
 * and the name tell the parts of a case apart. A method that gives a single result has one part without a name, and a file that names no environment has parts without a
 * variant.
 *
 * @param variant the environment, or {@code null}
 * @param name the name of the part, or {@code null}
 * @param outcome what the part came to
 * @param flaky whether the part passed only on a retry
 * @param durationMs how long the part took, when the file tells it; a validator refuses a negative number, the record itself does not
 * @param message what the part said, or {@code null}
 */
public record TestResultPart(@Nullable String variant, @Nullable String name, TestOutcome outcome, boolean flaky, @PositiveOrZero @Nullable Long durationMs,
        @Nullable String message) {

    /** The gravest part first, then by variant and by name: the order in which the parts of a case are kept and shown. */
    static final Comparator<TestResultPart> GRAVEST_FIRST = Comparator.comparing(TestResultPart::grade).reversed()
            .thenComparing(TestResultPart::variant, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(TestResultPart::name, Comparator.nullsFirst(Comparator.naturalOrder()));

    /**
     * A part of a result.
     *
     * @throws NullPointerException when {@code outcome} is {@code null}
     * @throws IllegalArgumentException when a part that is no pass is flaky
     */
    public TestResultPart {
        Objects.requireNonNull(outcome, "outcome");
        if (flaky && outcome != TestOutcome.PASS) {
            throw new IllegalArgumentException("only a pass can be flaky");
        }
    }

    ResultGrade grade() {
        return ResultGrade.of(outcome, flaky);
    }

    /**
     * What tells the part from the other parts of its case: the SHA-256 of the variant and the name, each with its length before it, so that no two pairs give one text.
     * Halves of surrogate pairs that stand alone stay apart ({@link Digests#textBytes}).
     *
     * @return the digest in lower-case hex
     */
    public String key() {
        return Digests.sha256Hex(field(variant) + field(name));
    }

    private static String field(@Nullable String text) {
        return text == null ? "-;" : text.length() + ":" + text + ";";
    }

    /** The result of this part when {@code other} is the same part in another file: the graver one, and the longer time. */
    TestResultPart mergedWith(TestResultPart other) {
        TestResultPart graver = grade().compareTo(other.grade()) >= 0 ? this : other;
        return new TestResultPart(variant, name, graver.outcome, graver.flaky, longer(durationMs, other.durationMs),
                ResultGrade.message(grade(), message, other.grade(), other.message));
    }

    private static @Nullable Long longer(@Nullable Long first, @Nullable Long second) {
        if (first == null || second == null) {
            return first == null ? second : first;
        }
        return Math.max(first, second);
    }
}
