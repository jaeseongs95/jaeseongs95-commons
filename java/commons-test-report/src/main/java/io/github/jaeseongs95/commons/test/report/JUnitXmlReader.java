// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import io.github.jaeseongs95.commons.base.XmlReaders;
import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * Reads the test cases of a JUnit XML file (Maven Surefire, Gradle, jest-junit, the junit reporter of Vitest, pytest {@code --junitxml}) in one streaming pass. The
 * parser reads no DTD and no external entity and refuses a document type, so an entity expansion (billion laughs) or an external entity (XXE) never runs; it refuses a
 * file deeper than {@link ReportLimits#maxXmlDepth()}. The output of a test ({@code system-out}, {@code system-err}) is never kept. Of a failure the whole message is
 * read, or, for an element without one, its whole text, which is often the stack trace.
 *
 * <p>The name of a test is {@code classname.name}, or {@code name} alone when the class name is empty or the name already starts with it (jest-junit writes the suite
 * title in both), made clean by {@link TestNames#clean}. The numbers of the cases it checks stand in the property that the caller names
 * ({@link JUnitOptions#caseIdProperty()}). A retry is read from the case itself: the Surefire elements {@code flakyFailure}, {@code flakyError}, {@code rerunFailure}
 * and {@code rerunError} and the element {@code rerun} each stand for one more attempt that failed.
 */
public final class JUnitXmlReader {

    /**
     * One attempt of a test that failed, and what it said.
     *
     * @param outcome how it failed
     * @param message what is kept of what it said, or {@code null}
     */
    public record FailedAttempt(TestOutcome outcome, @Nullable String message) {
    }

    /**
     * One element {@code testcase} as read: the result of a test and the numbers of the cases it checks, none without one.
     *
     * @param name the name of the test
     * @param caseIds the numbers of the cases, in the order they are given
     * @param outcome what the test itself came to, apart from the attempts below
     * @param failedAttempts the other attempts that the element tells of: those before a pass or a skip, or those that ran again after a failure
     * @param durationMs the time of the element in milliseconds, or {@code null} when it says none that can be held
     * @param message what the test said with this outcome, or {@code null}
     * @param line the line where the element starts
     */
    public record XmlCase(String name, List<String> caseIds, TestOutcome outcome, List<FailedAttempt> failedAttempts, @Nullable Long durationMs,
            @Nullable String message, long line) {

        /** A case as read; the lists are copied. */
        public XmlCase {
            caseIds = List.copyOf(caseIds);
            failedAttempts = List.copyOf(failedAttempts);
        }
    }

    private static final String TESTCASE = "testcase";
    private static final String PROPERTIES = "properties";
    private static final String PROPERTY = "property";

    /** A time longer than this many characters is no time; the parse of a decimal costs with the square of its length. */
    private static final int MAX_TIME_CHARS = 40;

    /** The elements of a case that tell its own outcome; a case without one passed. */
    private static final Map<String, TestOutcome> OUTCOMES = Map.of("failure", TestOutcome.FAIL, "error", TestOutcome.ERROR, "skipped", TestOutcome.SKIP);

    /** The elements of a case that stand for one more attempt that failed; {@code rerun} does not say how. */
    private static final Map<String, TestOutcome> RETRIES = Map.of("flakyFailure", TestOutcome.FAIL, "flakyError", TestOutcome.ERROR,
            "rerunFailure", TestOutcome.FAIL, "rerunError", TestOutcome.ERROR, "rerun", TestOutcome.FAIL);

    private JUnitXmlReader() {
    }

    /**
     * Reads every case of a file, in the order of the file.
     *
     * @param content the file, decompressed and bounded ({@link BoundedGzip#open}); it is not closed
     * @param options what the caller decides
     * @param sink takes each case as it is read
     * @return how many cases there were
     * @throws ReportFormatException when the file is no JUnit XML or breaks a limit, with the line
     */
    public static int read(InputStream content, JUnitOptions options, Consumer<XmlCase> sink) {
        XMLStreamReader xml;
        try {
            xml = XmlReaders.newFactory().createXMLStreamReader(content);
        } catch (XMLStreamException unreadable) {
            throw XmlParts.refusal(unreadable, 0);
        }
        Walk walk = new Walk(options, sink);
        try {
            try {
                while (xml.hasNext()) {
                    walk.event(xml, xml.next());
                }
            } finally {
                xml.close();
            }
        } catch (XMLStreamException broken) {
            long line = broken.getLocation() == null ? walk.line : broken.getLocation().getLineNumber();
            throw XmlParts.refusal(broken, line);
        }
        if (!walk.rooted) {
            throw new ReportFormatException(Problem.NOT_JUNIT, 0);
        }
        return walk.cases;
    }

    /**
     * How much an outcome weighs among what one attempt reports, and among the attempts of a test that never passed.
     *
     * @param outcome the outcome
     * @return the weight, more for a graver outcome: error, failure, skip, pass
     */
    public static int rank(TestOutcome outcome) {
        return switch (outcome) {
            case ERROR -> 3;
            case FAIL -> 2;
            case SKIP -> 1;
            case PASS -> 0;
        };
    }

    /**
     * The time of a case in seconds, as JUnit XML writes it (a decimal, sometimes with group commas), in milliseconds; null when it says none, which is no reason to
     * refuse the results of the file. An exponent may name a number that Java cannot hold.
     */
    static @Nullable Long millis(@Nullable String seconds) {
        if (seconds == null || seconds.isBlank() || seconds.length() > MAX_TIME_CHARS) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(seconds.strip().replace(",", "")).movePointRight(3);
            return value.signum() < 0 || value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0 ? null : value.longValue();
        } catch (NumberFormatException | ArithmeticException notATime) {
            return null;
        }
    }

    /** The state of the pass. */
    @RequiredArgsConstructor
    private static final class Walk {

        private final JUnitOptions options;
        private final Consumer<XmlCase> sink;
        private int depth;
        private boolean rooted;
        private int cases;
        private long line;
        private @Nullable Open open;

        void event(XMLStreamReader xml, int event) {
            line = xml.getLocation() == null ? line : xml.getLocation().getLineNumber();
            switch (event) {
                case XMLStreamConstants.DTD -> throw new ReportFormatException(Problem.DOCTYPE, line);
                case XMLStreamConstants.ENTITY_REFERENCE -> throw new ReportFormatException(Problem.MALFORMED_XML, line);
                case XMLStreamConstants.START_ELEMENT -> start(xml);
                case XMLStreamConstants.END_ELEMENT -> end();
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> text(xml);
                default -> {
                    // comments, processing instructions and the document events carry nothing of a test
                }
            }
        }

        private void start(XMLStreamReader xml) {
            depth++;
            XmlParts.requireDepth(depth, options.limits().maxXmlDepth(), line);
            String name = xml.getLocalName();
            if (depth == 1) {
                if (!"testsuites".equals(name) && !"testsuite".equals(name)) {
                    throw new ReportFormatException(Problem.NOT_JUNIT, line);
                }
                rooted = true;
                return;
            }
            if (open == null) {
                if (TESTCASE.equals(name)) {
                    cases++;
                    open = new Open(options, depth, line, XmlParts.attribute(xml, "classname"), XmlParts.attribute(xml, "name"),
                            XmlParts.attribute(xml, "time"));
                }
                return;
            }
            if (depth == open.depth + 1) {
                open.inProperties = PROPERTIES.equals(name);
                open.child(name, XmlParts.attribute(xml, "message"), depth);
            } else if (depth == open.depth + 2 && open.inProperties && PROPERTY.equals(name)
                    && options.caseIdProperty().equals(XmlParts.attribute(xml, "name"))) {
                open.caseIds(XmlParts.attribute(xml, "value"), line);
            }
        }

        private void end() {
            if (open != null) {
                if (depth == open.depth) {
                    sink.accept(open.finish());
                    open = null;
                } else if (depth == open.textDepth) {
                    open.closeText();
                }
            }
            depth--;
        }

        private void text(XMLStreamReader xml) {
            if (open != null && open.textDepth == depth) {
                open.append(xml.getTextCharacters(), xml.getTextStart(), xml.getTextLength());
            }
        }
    }

    /** A case being read. */
    @RequiredArgsConstructor
    private static final class Open {

        private final JUnitOptions options;
        private final int depth;
        private final long line;
        private final @Nullable String classname;
        private final @Nullable String name;
        private final @Nullable String time;
        private final Set<String> caseIds = new LinkedHashSet<>();
        private boolean inProperties;
        private TestOutcome outcome = TestOutcome.PASS;
        private @Nullable String message;
        private final List<FailedAttempt> failedAttempts = new ArrayList<>();
        private int textDepth = -1;
        /** The element whose text is read, because it has no message. */
        private String textOf = "";
        private @Nullable StringBuilder text;

        /** Reads the numbers of one property; a text that is no number and a number given twice are refused. */
        void caseIds(@Nullable String value, long at) {
            for (String part : value == null ? List.of("") : List.of(value.split(",", -1))) {
                String caseId = part.strip();
                if (!options.validCaseId().test(caseId) || !caseIds.add(caseId)) {
                    throw new ReportFormatException(Problem.BAD_KEY, at, options.caseIdProperty());
                }
            }
        }

        void child(String element, @Nullable String messageAttribute, int at) {
            if (!OUTCOMES.containsKey(element) && !RETRIES.containsKey(element)) {
                return;
            }
            if (messageAttribute != null && !messageAttribute.isBlank()) {
                remember(element, messageAttribute);
            } else {
                textDepth = at;
                textOf = element;
                text = new StringBuilder();
            }
        }

        void append(char[] chars, int start, int length) {
            Objects.requireNonNull(text).append(chars, start, length);
        }

        void closeText() {
            remember(textOf, Objects.requireNonNull(text).toString());
            textDepth = -1;
            text = null;
        }

        /** Keeps what an element tells; of several outcomes of the case the gravest one counts, with a message of its own. */
        private void remember(String element, String said) {
            String kept = options.message().apply(said);
            TestOutcome retried = RETRIES.get(element);
            if (retried != null) {
                failedAttempts.add(new FailedAttempt(retried, kept));
                return;
            }
            TestOutcome found = Objects.requireNonNull(OUTCOMES.get(element));
            if (rank(found) > rank(outcome)) {
                outcome = found;
                message = kept;
            } else if (found == outcome && message == null) {
                message = kept;
            }
        }

        XmlCase finish() {
            if (name == null || name.isBlank()) {
                throw new ReportFormatException(Problem.BAD_FIELD, line, "name");
            }
            String testName = name.strip();
            String owner = classname == null ? "" : classname.strip();
            String fullName = owner.isEmpty() || testName.startsWith(owner + " ") || Objects.equals(testName, owner) ? testName : owner + "." + testName;
            return new XmlCase(TestNames.clean(fullName), List.copyOf(caseIds), outcome, failedAttempts, millis(time), message, line);
        }
    }
}
