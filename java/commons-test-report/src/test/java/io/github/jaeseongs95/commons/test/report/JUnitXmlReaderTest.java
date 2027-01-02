// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import static io.github.jaeseongs95.commons.test.report.Reports.utf8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import io.github.jaeseongs95.commons.test.report.JUnitXmlReader.FailedAttempt;
import io.github.jaeseongs95.commons.test.report.JUnitXmlReader.XmlCase;
import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class JUnitXmlReaderTest {

    private static final String PROPERTY = "example.case_id";

    /** A text that stands for what a file holds: no refusal and no case may carry it. */
    private static final String SECRET = "s3cr3t-content-marker";

    private static final Pattern CASE = Pattern.compile("C-\\d{4}");

    private static final String SUREFIRE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite name="org.example.CartTest" tests="4" failures="1" errors="0" skipped="1">
              <properties><property name="java.version" value="25"/></properties>
              <testcase name="addsItem" classname="org.example.CartTest" time="0.012">
                <properties><property name="example.case_id" value="C-0001"/></properties>
              </testcase>
              <testcase name="removesItem" classname="org.example.CartTest" time="1,234.5">
                <properties><property name="example.case_id" value="C-0002, C-0003"/></properties>
                <flakyFailure message="expected 1 but was 2" type="org.opentest4j.AssertionFailedError">
                  <stackTrace>at org.example.CartTest.removesItem(CartTest.java:42)</stackTrace>
                  <system-out>%s</system-out>
                </flakyFailure>
              </testcase>
              <testcase name="totals" classname="org.example.CartTest" time="0.5">
                <properties><property name="tier" value="slow"/><property name="example.case_id" value="C-0004"/></properties>
                <failure message="total was 0" type="java.lang.AssertionError">java.lang.AssertionError: total was 0
                    at org.example.CartTest.totals(CartTest.java:50)</failure>
                <rerunFailure message="total was 0" type="java.lang.AssertionError"/>
                <rerunFailure message="total was 0" type="java.lang.AssertionError"/>
                <system-out>%s</system-out>
                <system-err>%s</system-err>
              </testcase>
              <testcase name="slow" classname="org.example.CartTest">
                <properties><property name="example.case_id" value="C-0005"/></properties>
                <skipped message="disabled on CI"/>
              </testcase>
              <testcase name="isListed" classname="org.example.CartTest"/>
            </testsuite>
            """.formatted(SECRET, SECRET, SECRET);

    private static JUnitOptions options() {
        return new JUnitOptions(PROPERTY, caseId -> CASE.matcher(caseId).matches(), raw -> ResultMessage.of(raw, text -> text), Reports.LIMITS);
    }

    private static List<XmlCase> cases(String xml) {
        List<XmlCase> cases = new ArrayList<>();
        JUnitXmlReader.read(utf8(xml), options(), cases::add);
        return cases;
    }

    private static ReportFormatException refusal(InputStream xml) {
        try {
            JUnitXmlReader.read(xml, options(), _ -> { });
        } catch (ReportFormatException refused) {
            assertThat(refused.getCause()).isNull();
            return refused;
        }
        throw new AssertionError("not refused");
    }

    private static ReportFormatException refusal(String xml) {
        return refusal(utf8(xml));
    }

    // TODO-CASE Surefire XML gives each test its outcome, time, numbers and failed attempts, and keeps the message, not the text beside it or the output
    @Test
    void surefire() {
        List<XmlCase> cases = cases(SUREFIRE);

        assertThat(cases).extracting(XmlCase::name).containsExactly("org.example.CartTest.addsItem", "org.example.CartTest.removesItem",
                "org.example.CartTest.totals", "org.example.CartTest.slow", "org.example.CartTest.isListed");
        assertThat(cases).extracting(XmlCase::caseIds).containsExactly(List.of("C-0001"), List.of("C-0002", "C-0003"), List.of("C-0004"), List.of("C-0005"),
                List.of());
        assertThat(cases).extracting(XmlCase::outcome).containsExactly(TestOutcome.PASS, TestOutcome.PASS, TestOutcome.FAIL, TestOutcome.SKIP,
                TestOutcome.PASS);
        assertThat(cases).extracting(XmlCase::durationMs).containsExactly(12L, 1_234_500L, 500L, null, null);
        assertThat(cases).extracting(XmlCase::message).containsExactly(null, null, "total was 0", "disabled on CI", null);
        assertThat(cases.get(1).failedAttempts()).containsExactly(new FailedAttempt(TestOutcome.FAIL, "expected 1 but was 2"));
        assertThat(cases.get(2).failedAttempts()).containsExactly(new FailedAttempt(TestOutcome.FAIL, "total was 0"),
                new FailedAttempt(TestOutcome.FAIL, "total was 0"));
        assertThat(cases.toString()).doesNotContain(SECRET, "CartTest.java");
    }

    // TODO-CASE the class name is put before a name only when the name does not start with it, and a pytest rerun is a failed attempt
    @Test
    void otherReporters() {
        XmlCase jest = cases("<testsuites name=\"jest tests\"><testsuite name=\"Cart\"><testcase classname=\"Cart totals\" name=\"Cart totals\">"
                + "<failure>Error: expect(received).toBe(expected)\nExpected: 3</failure></testcase></testsuite></testsuites>").getFirst();
        assertThat(jest.name()).isEqualTo("Cart totals");
        assertThat(jest.message()).isEqualTo("Error: expect(received).toBe(expected)\nExpected: 3");

        XmlCase pytest = cases("<testsuites><testsuite name=\"pytest\"><testcase classname=\"tests.test_cart\" name=\"test_total\" time=\"0.002\">"
                + "<rerun message=\"flaky\">assert 0 == 3</rerun></testcase></testsuite></testsuites>").getFirst();
        assertThat(pytest.name()).isEqualTo("tests.test_cart.test_total");
        assertThat(pytest.outcome()).isEqualTo(TestOutcome.PASS);
        assertThat(pytest.failedAttempts()).containsExactly(new FailedAttempt(TestOutcome.FAIL, "flaky"));
    }

    // TODO-CASE of several outcomes of one element the gravest counts with its own message, and a case without time, text or class is still read
    @Test
    void outcomePrecedenceRetriesAndHelperBoundaries() {
        String xml = "<testsuite name=\"s\">"
                + "<testcase classname=\"A\" name=\"escalates\" time=\"1,234.567\" file=\"" + "p".repeat(1001) + "\">"
                + "<skipped message=\"skip-msg\"/><failure message=\"fail-1\"/><failure message=\"fail-2\"/>"
                + "<error message=\"err-1\"/><rerunFailure message=\"retry-1\"/><rerunError message=\"retry-2\"/></testcase>"
                + "<testcase classname=\"A\" name=\"staysError\" time=\"-0.1\"><error message=\"err-first\"/><failure message=\"fail-later\"/></testcase>"
                + "<testcase classname=\"A\" name=\"A\"><failure>\n  \n</failure></testcase>"
                + "<testcase classname=\"A\" name=\"A sub\" time=\"not-a-number\"/>"
                + "<testcase name=\"noClass\" time=\"99999999999999999999\"/>"
                + "<testcase name=\"tooLongTime\" time=\"" + "1".repeat(41) + "\"/>"
                + "<testcase name=\"blank\"><failure message=\" \">  \n\t\n</failure></testcase>"
                + "</testsuite>";

        List<XmlCase> cases = cases(xml);

        assertThat(cases).hasSize(7);
        assertThat(cases.getFirst().outcome()).isEqualTo(TestOutcome.ERROR);
        assertThat(cases.getFirst().durationMs()).isEqualTo(1_234_567L);
        assertThat(cases.getFirst().failedAttempts()).containsExactly(new FailedAttempt(TestOutcome.FAIL, "retry-1"),
                new FailedAttempt(TestOutcome.ERROR, "retry-2"));
        assertThat(cases.getFirst().message()).as("the message of the error, not the reason of the skip").isEqualTo("err-1");
        assertThat(cases.get(1).outcome()).isEqualTo(TestOutcome.ERROR);
        assertThat(cases.get(1).durationMs()).isNull();
        assertThat(cases.get(2).name()).isEqualTo("A");
        assertThat(cases.get(2).message()).isNull();
        assertThat(cases.get(3).name()).isEqualTo("A sub");
        assertThat(cases.get(3).durationMs()).isNull();
        assertThat(cases.get(4).name()).isEqualTo("noClass");
        assertThat(cases.get(4).durationMs()).isNull();
        assertThat(cases.get(5).durationMs()).isNull();
        assertThat(cases.get(6).message()).as("a blank message and a blank text").isNull();
        assertThat(JUnitXmlReader.millis("   ")).isNull();
    }

    // TODO-CASE a time that no number of milliseconds holds, however its exponent is written, is left out and the case is read
    @Test
    void aTimeOutOfRangeIsNoTime() {
        for (String time : List.of("1e2147483647", "1e2147483644", "1e999999999", "1e-2147483648", "9223372036854775.808", "-1")) {
            assertThat(durationOf(time)).as(time).isNull();
        }
        assertThat(durationOf("1e-2147483647")).isZero();
        assertThat(durationOf("9223372036854775.807")).isEqualTo(Long.MAX_VALUE);
        assertThat(durationOf("1.5e1")).isEqualTo(15_000);
    }

    private static @Nullable Long durationOf(String time) {
        List<XmlCase> cases = cases("<testsuite><testcase classname=\"A\" name=\"b\" time=\"" + time + "\"/></testsuite>");
        assertThat(cases).hasSize(1);
        return cases.getFirst().durationMs();
    }

    // TODO-CASE a message attribute of several lines and a failure text without a message are both kept whole, however long
    @Test
    void aMessageIsKeptWholeFromAnAttributeOrATextBody() {
        String trace = "java.lang.AssertionError: total was 0\n\tat CartTest.java:12";
        assertThat(cases("<testsuite><testcase name=\"a\"><failure message=\"expected 1&#10;but was 2\">not kept</failure></testcase>"
                + "<testcase name=\"b\"><failure>" + trace + "</failure></testcase>"
                + "<testcase name=\"c\"><failure>" + "x".repeat(200_000) + "</failure></testcase></testsuite>"))
                .extracting(XmlCase::message).containsExactly("expected 1\nbut was 2", trace, "x".repeat(200_000));
    }

    // TODO-CASE what the caller keeps of a message is what a case and its failed attempts carry
    @Test
    void theCallerDecidesWhatIsKeptOfAMessage() {
        JUnitOptions masked = new JUnitOptions(PROPERTY, _ -> true, raw -> ResultMessage.of(raw, text -> text.replace(SECRET, "[hidden]")),
                Reports.LIMITS);
        List<XmlCase> cases = new ArrayList<>();

        JUnitXmlReader.read(utf8("<testsuite><testcase name=\"t\"><failure message=\"see " + SECRET + "\"/><rerunFailure message=\"" + SECRET
                + "\"/></testcase></testsuite>"), masked, cases::add);

        assertThat(cases.getFirst().message()).isEqualTo("see [hidden]");
        assertThat(cases.getFirst().failedAttempts()).containsExactly(new FailedAttempt(TestOutcome.FAIL, "[hidden]"));
    }

    // TODO-CASE a property of a case number that holds no number, a wrong one or one twice is refused with its line and the name of the property
    @Test
    void aWrongCaseNumberIsRefused() {
        List<String> many = IntStream.rangeClosed(1, 201).mapToObj("C-%04d"::formatted).toList();
        assertThat(cases("<testsuite><testcase name=\"t\"><properties><property name=\"example.case_id\" value=\"" + String.join(",", many)
                + "\"/></properties></testcase></testsuite>")).singleElement().satisfies(read -> assertThat(read.caseIds()).isEqualTo(many));

        for (String value : List.of("", " ", "C-1", "c-0001", "C-0001,", "C-0001,C-0001")) {
            ReportFormatException refused = refusal("<testsuite>\n<testcase name=\"t\"><properties>\n"
                    + "<property name=\"example.case_id\" value=\"" + value + "\"/></properties></testcase></testsuite>");
            assertThat(refused.problem()).as(value).isEqualTo(Problem.BAD_KEY);
            assertThat(refused.line()).as(value).isEqualTo(3);
            assertThat(refused.field()).as(value).contains(PROPERTY);
        }
    }

    // TODO-CASE only a property of the test itself names its cases, not one of a suite or of a deeper element
    @Test
    void onlyThePropertyOfTheTestCounts() {
        String property = "<properties><property name=\"example.case_id\" value=\"C-0001\"/></properties>";

        assertThat(cases("<testsuite>" + property + "<testcase name=\"t\"/></testsuite>")).singleElement()
                .satisfies(read -> assertThat(read.caseIds()).isEmpty());
        assertThat(cases("<testsuite><testcase name=\"t\"><system-out>" + property + "</system-out></testcase></testsuite>")).singleElement()
                .satisfies(read -> assertThat(read.caseIds()).isEmpty());
    }

    // TODO-CASE XXE, billion laughs and any document type are refused before an entity is read, and the refusal holds no text of the file
    @Test
    void doctypeIsRefused() {
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE testsuite [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <testsuite><testcase name="&x;"/></testsuite>
                """;
        String laughs = """
                <?xml version="1.0"?>
                <!DOCTYPE lolz [<!ENTITY lol "lol"><!ENTITY lol1 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">
                <!ENTITY lol2 "&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;">]>
                <testsuite><testcase name="&lol2;" classname="%s"/></testsuite>
                """.formatted(SECRET);
        assertThat(refusal(xxe).problem()).isEqualTo(Problem.DOCTYPE);
        ReportFormatException refused = refusal(laughs);
        assertThat(refused.problem()).isEqualTo(Problem.DOCTYPE);
        assertThat(refused.line()).isBetween(2L, 3L);
        assertThat(refused.getMessage()).doesNotContain(SECRET, "lol");
        assertThat(refusal("<testsuite><testcase name=\"&undeclared;\"/></testsuite>").problem()).isEqualTo(Problem.MALFORMED_XML);
        assertThat(refusal("<testsuite><testcase classname='a' name='b'>&custom;</testcase></testsuite>").problem()).isEqualTo(Problem.MALFORMED_XML);
    }

    // TODO-CASE deep nesting, a root that is no test suite and a case without a name are refused, while many attributes and many cases are read
    @Test
    void xmlLimits() {
        assertThat(refusal("<testsuite>" + "<a>".repeat(40) + "</a>".repeat(40) + "</testsuite>").problem()).isEqualTo(Problem.TOO_DEEP);
        assertThat(refusal("<html><body/></html>").problem()).isEqualTo(Problem.NOT_JUNIT);
        for (String nameless : List.of("<testsuite><testcase classname=\"A\"/></testsuite>", "<testsuite><testcase name=\"   \"/></testsuite>")) {
            ReportFormatException refused = refusal(nameless);
            assertThat(refused.problem()).isEqualTo(Problem.BAD_FIELD);
            assertThat(refused.field()).contains("name");
        }

        StringBuilder attributes = new StringBuilder("<testsuite><testcase name=\"t\"");
        for (int i = 0; i < 70; i++) {
            attributes.append(" a").append(i).append("=\"v\"");
        }
        assertThat(cases(attributes.append("/></testsuite>").toString())).hasSize(1);
        assertThat(JUnitXmlReader.read(utf8("<testsuite>" + "<testcase name=\"t\"/>".repeat(100_001) + "</testsuite>"), options(), _ -> { }))
                .isEqualTo(100_001);
    }

    // TODO-CASE bytes that are no UTF-8 are refused as such, a refusal of a lower stream passes as it is, and a failing stream is broken XML
    @Test
    void whatTheStreamDoesIsToldApart() throws IOException {
        byte[] badUtf8 = {'<', 't', 'e', 's', 't', 's', 'u', 'i', 't', 'e', '>', (byte) 0xFF, (byte) 0xFE};
        assertThat(refusal(new ByteArrayInputStream(badUtf8)).problem()).isEqualTo(Problem.BAD_ENCODING);

        InputStream bounded = new InputStream() {
            @Override
            public int read() {
                throw new ReportFormatException(Problem.EXPANDS_TOO_MUCH, 7);
            }
        };
        assertThat(refusal(bounded).problem()).isEqualTo(Problem.EXPANDS_TOO_MUCH);

        try (InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("simulated read failure");
            }
        }) {
            assertThatThrownBy(() -> JUnitXmlReader.read(failing, options(), _ -> { })).isInstanceOfSatisfying(ReportFormatException.class,
                    e -> assertThat(e.problem()).isEqualTo(Problem.MALFORMED_XML));
        }
    }
}
