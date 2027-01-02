// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which compiler arguments turn a warning off (CheckCompilerWarningsTask). */
@VeridgerKind("UNIT")
class CheckCompilerWarningsTaskTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0924")
    @CsvSource(delimiter = '|', textBlock = """
            -Xlint:all,-processing -Werror -parameters     | 0
            -Xlint -Werror                                 | 0
            -Xlint:all,-restricted -Werror                 | 1
            -Xlint:all -Xlint:-unchecked,-rawtypes -Werror | 2
            -Xlint:all -Xlint:none -Werror                 | 1
            -Xlint:all -nowarn -Werror                     | 1
            -Xlint:unchecked -Werror                       | 1
            -Xlint:all                                     | 1
            """)
    void eachSpellingThatTurnsAWarningOffIsAProblem(String arguments, int problems) {
        List<String> found = CheckCompilerWarningsTask.problems(Stream.of(arguments.split(" ")).toList());
        assertEquals(problems, found.size(), found.toString());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0925")
    void warningsTurnedOffInTheTaskAreAProblem() {
        assertEquals(1, CheckCompilerWarningsTask.problems(List.of("-Xlint:all", "-Werror", "options.isWarnings = false")).size());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0926")
    void failOnErrorDisabledAndArgfilesAreProblems() {
        assertEquals(1, CheckCompilerWarningsTask.problems(List.of("-Xlint:all", "-Werror", "options.isFailOnError = false")).size());
        assertEquals(1, CheckCompilerWarningsTask.problems(List.of("-Xlint:all", "-Werror", "@extra-args.txt")).size());
    }
}
