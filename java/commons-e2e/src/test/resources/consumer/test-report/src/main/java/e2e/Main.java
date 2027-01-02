// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.github.jaeseongs95.commons.test.report.CoverageReports;
import io.github.jaeseongs95.commons.test.report.JUnitOptions;
import io.github.jaeseongs95.commons.test.report.JUnitXmlReader;
import io.github.jaeseongs95.commons.test.report.ReportLimits;

/** Reads a JUnit XML report and an lcov report. No Jakarta Validation API is here. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        ReportLimits limits = new ReportLimits(1_000_000, 64, 64);
        String junit = "<testsuite><testcase name='adds' classname='sample.SampleTest'/>"
                + "<testcase name='fails' classname='sample.SampleTest'><failure message='no'/></testcase></testsuite>";
        List<String> outcomes = new ArrayList<>();
        JUnitXmlReader.read(new ByteArrayInputStream(junit.getBytes(StandardCharsets.UTF_8)),
                new JUnitOptions("caseId", id -> true, message -> message, limits), each -> outcomes.add(each.outcome().token()));
        System.out.println("e2e.junit=" + outcomes);

        CoverageReports coverage = new CoverageReports();
        coverage.add(new ByteArrayInputStream("SF:a.js\nDA:1,1\nDA:2,0\nend_of_record\n".getBytes(StandardCharsets.UTF_8)), path -> path, limits);
        System.out.println("e2e.coverage=" + coverage.total().lines().covered() + "/" + coverage.total().lines().total());
        System.out.println("e2e.validation=" + present("jakarta.validation.Validator"));
    }

    private static boolean present(String type) {
        try {
            Class.forName(type, false, Main.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }
}
