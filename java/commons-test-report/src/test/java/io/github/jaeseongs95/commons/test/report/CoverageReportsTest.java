// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import static io.github.jaeseongs95.commons.test.report.Reports.utf8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CoverageReportsTest {

    /** Line 3 ran in part, line 4 did not run, and line 5 has two branches, of which one ran. */
    private static final String JACOCO_UNIT = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
            <report name="shop">
              <sessioninfo id="build" start="1" dump="2"/>
              <package name="org/shop">
                <class name="org/shop/Cart" sourcefilename="Cart.java">
                  <method name="add" desc="()V" line="3"><counter type="LINE" missed="1" covered="2"/></method>
                </class>
                <sourcefile name="Cart.java">
                  <line nr="3" mi="1" ci="2" mb="0" cb="0"/>
                  <line nr="4" mi="3" ci="0" mb="0" cb="0"/>
                  <line nr="5" mi="0" ci="4" mb="1" cb="1"/>
                  <counter type="LINE" missed="1" covered="2"/>
                </sourcefile>
              </package>
            </report>
            """;

    /** The same file in the integration tests, which ran line 4 and both branches of line 5. */
    private static final String JACOCO_INTEGRATION = """
            <report name="shop"><package name="org/shop"><sourcefile name="Cart.java">
              <line nr="3" mi="3" ci="0" mb="0" cb="0"/>
              <line nr="4" mi="0" ci="3" mb="0" cb="0"/>
              <line nr="5" mi="0" ci="4" mb="0" cb="2"/>
            </sourcefile></package></report>
            """;

    private static final String PYTHON = """
            <?xml version="1.0" ?>
            <coverage version="7.11.0" line-rate="0.5" branch-rate="0.5">
              <sources><source>/work/tools</source></sources>
              <packages><package name="."><classes>
                <class name="badge.py" filename="badge.py"><methods/><lines>
                  <line number="1" hits="1"/>
                  <line number="2" hits="1" branch="true" condition-coverage="50% (1/2)" missing-branches="4"/>
                  <line number="4" hits="0"/>
                </lines></class>
              </classes></package></packages>
            </coverage>
            """;

    /** Branch 0 ran in the first record and branch 1 in the second: together both ran. */
    private static final String LCOV = """
            TN:
            SF:src/index.js
            FN:1,main
            DA:1,5
            DA:2,0
            BRDA:1,0,0,2
            BRDA:1,0,1,-
            LF:2
            LH:1
            end_of_record
            TN:second
            SF:src/index.js
            DA:1,1
            BRDA:1,0,0,0
            BRDA:1,0,1,1
            end_of_record
            """;

    private static CoverageReports measured(String... reports) throws IOException {
        CoverageReports measured = new CoverageReports();
        for (String report : reports) {
            measured.add(utf8(report), UnaryOperator.identity(), Reports.LIMITS);
        }
        return measured;
    }

    private static Coverage read(String... reports) throws IOException {
        return measured(reports).total();
    }

    private static Coverage coverage(long lines, long ran, long branches, long branchesRan) {
        return new Coverage(new Coverage.Part(lines, ran), new Coverage.Part(branches, branchesRan));
    }

    // TODO-CASE JaCoCo, Cobertura and lcov reports add up, a line that several reports measure counts once, and equal names in two packages are two files
    @Test
    void reportsOfModulesAndLanguagesAddUp() throws IOException {
        assertThat(read(JACOCO_UNIT)).isEqualTo(coverage(3, 2, 2, 1));
        assertThat(read(JACOCO_UNIT, JACOCO_INTEGRATION)).isEqualTo(coverage(3, 3, 2, 2));
        assertThat(read(PYTHON)).isEqualTo(coverage(3, 2, 2, 1));
        assertThat(read(LCOV)).isEqualTo(coverage(2, 1, 2, 2));
        assertThat(read(JACOCO_UNIT, PYTHON, LCOV, JACOCO_INTEGRATION)).isEqualTo(coverage(8, 6, 6, 5));

        CoverageReports packages = new CoverageReports();
        packages.add(utf8(LCOV), name -> "one/" + name, Reports.LIMITS);
        packages.add(utf8(LCOV), name -> "two/" + name, Reports.LIMITS);
        assertThat(packages.files()).isEqualTo(2);
        assertThat(packages.total()).isEqualTo(coverage(4, 2, 4, 4));
    }

    // TODO-CASE the same file of two modules, told by the report name or the group names, is two files
    @Test
    void theSameFileOfTwoModulesCountsTwice() throws IOException {
        String file = "<package name=\"p\"><sourcefile name=\"A.java\"><line nr=\"1\" ci=\"%d\"/></sourcefile></package>";
        String ran = file.formatted(1);
        String missed = file.formatted(0);

        assertThat(read("<report name=\"one\">" + ran + "</report>", "<report name=\"two\">" + missed + "</report>")).isEqualTo(coverage(2, 1, 0, 0));
        assertThat(read("<report name=\"all\"><group name=\"one\">" + ran + "</group><group name=\"two\">" + missed + "</group></report>"))
                .isEqualTo(coverage(2, 1, 0, 0));
        assertThat(read("<report name=\"all\"><group name=\"a\"><group name=\"b\">" + ran + "</group></group><group name=\"b\">" + missed
                + "</group>" + missed + "</report>")).as("the names of all groups around a file count").isEqualTo(coverage(3, 1, 0, 0));
        // an aggregate report and the report of the module name the file in two ways
        assertThat(read("<report name=\"all\"><group name=\"one\">" + ran + "</group></report>", "<report name=\"one\">" + ran + "</report>"))
                .isEqualTo(coverage(2, 2, 0, 0));
        assertThat(read("<report name=\"one\">" + missed + "</report>", "<report name=\"one\">" + ran + "</report>")).isEqualTo(coverage(1, 1, 0, 0));
    }

    // TODO-CASE a report that begins with a byte order mark is read by its own format
    @Test
    void aByteOrderMarkDoesNotDecideTheFormat() throws IOException {
        String mark = "\uFEFF";

        assertThat(read(mark + LCOV)).isEqualTo(coverage(2, 1, 2, 2));
        assertThat(read(mark + JACOCO_UNIT)).isEqualTo(coverage(3, 2, 2, 1));
        assertThat(read(mark + PYTHON)).isEqualTo(coverage(3, 2, 2, 1));
    }

    // TODO-CASE XML that begins with white space, after a byte order mark too, is read as XML
    @Test
    void whiteSpaceDoesNotDecideTheFormat() throws IOException {
        String cobertura = PYTHON.substring(PYTHON.indexOf("<coverage"));

        assertThat(read(" \t\r\n" + JACOCO_INTEGRATION)).isEqualTo(coverage(3, 2, 2, 2));
        assertThat(read("\n\n" + cobertura)).isEqualTo(coverage(3, 2, 2, 1));
        assertThat(read("\uFEFF" + " ".repeat(4096) + cobertura)).isEqualTo(coverage(3, 2, 2, 1));
        assertThatThrownBy(() -> read(" ".repeat(4097) + cobertura)).isInstanceOfSatisfying(ReportFormatException.class,
                refused -> assertThat(refused.problem()).isEqualTo(Problem.NOT_COVERAGE));
    }

    static Stream<Arguments> brokenReports() {
        return Stream.of(
                Arguments.of("", Problem.NOT_COVERAGE, 1L),
                Arguments.of("{\"total\": 1}\n", Problem.NOT_COVERAGE, 1L),
                Arguments.of("<testsuite/>", Problem.NOT_COVERAGE, 1L),
                Arguments.of("<report name=\"empty\"/>", Problem.NO_LINES, 0L),
                Arguments.of("<report>\n<package name=\"p\">\n<sourcefile name=\"A.java\">\n<line nr=\"x\" ci=\"1\"/></sourcefile></package></report>",
                        Problem.BAD_COVERAGE, 4L),
                Arguments.of("<report>\n<line nr=\"1\" ci=\"1\" cb=\"0\" mb=\"0\"/></report>", Problem.BAD_COVERAGE, 2L),
                Arguments.of("<coverage>\n<class filename=\"a.py\">\n<line number=\"1\" hits=\"1\" branch=\"true\" condition-coverage=\"150% (3/2)\"/></class></coverage>",
                        Problem.BAD_COVERAGE, 3L),
                Arguments.of("<report>\n<package name=\"p\">", Problem.MALFORMED_XML, 2L),
                Arguments.of("<!DOCTYPE report [<!ENTITY x SYSTEM \"file:///no/such/file\">]>\n<report>\n<package name=\"p\">&x;</package></report>",
                        Problem.MALFORMED_XML, 3L),
                Arguments.of("<report>\n" + "<group name=\"g\">".repeat(Reports.LIMITS.maxXmlDepth()), Problem.TOO_DEEP, 2L),
                Arguments.of("TN:\nSF:a.js\nDA:1\nend_of_record\n", Problem.BAD_COVERAGE, 3L),
                Arguments.of("DA:1,1\n", Problem.BAD_COVERAGE, 1L),
                Arguments.of("SF:a.js\nDA:0,1\nend_of_record\n", Problem.BAD_COVERAGE, 2L),
                Arguments.of("SF:a.js\nDA:1,1\n", Problem.BAD_COVERAGE, 2L));
    }

    // TODO-CASE a report of no known format, that breaks its format, was cut off, nests too deep or refers to an entity is refused with problem and line
    @ParameterizedTest
    @MethodSource("brokenReports")
    void aBrokenReportIsRefusedWithItsLine(String report, Problem problem, long line) {
        assertThatThrownBy(() -> read(report)).isInstanceOfSatisfying(ReportFormatException.class, refused -> {
            assertThat(refused.problem()).isEqualTo(problem);
            assertThat(refused.line()).isEqualTo(line);
        });
    }

    // TODO-CASE an lcov line that is no UTF-8 is refused with its line
    @Test
    void anLcovLineThatIsNoUtf8IsRefused() {
        byte[] bytes = {'S', 'F', ':', 'a', '\n', 'D', 'A', ':', (byte) 0xC3, '(', '\n'};

        assertThatThrownBy(() -> new CoverageReports().add(new ByteArrayInputStream(bytes), UnaryOperator.identity(), Reports.LIMITS))
                .isInstanceOfSatisfying(ReportFormatException.class, refused -> {
                    assertThat(refused.problem()).isEqualTo(Problem.BAD_ENCODING);
                    assertThat(refused.line()).isEqualTo(2);
                });
    }

    // TODO-CASE a share is rounded down to one decimal and reached by the counted numbers, without overflow, and more covered than there are is refused
    @Test
    void theShareOfAPart() {
        Coverage.Part part = new Coverage.Part(1_000_000, 799_999);

        assertThat(part.percent()).isEqualTo(new BigDecimal("79.9"));
        assertThat(part.reaches(80)).isFalse();
        assertThat(part.reaches(79)).isTrue();
        assertThat(new Coverage.Part(0, 0).percent()).isNull();
        assertThat(new Coverage.Part(0, 0).reaches(80)).isTrue();
        assertThat(new Coverage.Part(Long.MAX_VALUE, Long.MAX_VALUE).reaches(100)).isTrue();
        assertThat(new Coverage.Part(Long.MAX_VALUE, Long.MAX_VALUE).percent()).isEqualTo(new BigDecimal("100.0"));
        assertThatThrownBy(() -> new Coverage.Part(1, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Coverage.Part(1, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}
