// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import io.github.jaeseongs95.commons.base.XmlReaders;
import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * Reads a coverage report in XML in one streaming pass: that of JaCoCo (root {@code report}) or that of coverage.py, which has the form of Cobertura (root
 * {@code coverage}). Both name a document type, which is passed over: the parser reads no DTD and no external entity, and a reference to an entity that the document
 * declares is refused.
 */
final class CoverageXmlReader {

    private CoverageXmlReader() {
    }

    static void read(InputStream content, CoverageReports into, int maxDepth) {
        XMLStreamReader xml;
        try {
            xml = XmlReaders.newFactory().createXMLStreamReader(content);
        } catch (XMLStreamException unreadable) {
            throw XmlParts.refusal(unreadable, 0);
        }
        Walk walk = new Walk(into, maxDepth);
        try {
            try {
                while (xml.hasNext()) {
                    walk.event(xml, xml.next());
                }
            } finally {
                xml.close();
            }
        } catch (XMLStreamException broken) {
            throw XmlParts.refusal(broken, broken.getLocation() == null ? walk.at : broken.getLocation().getLineNumber());
        }
    }

    /** The state of the pass. */
    @RequiredArgsConstructor
    private static final class Walk {

        /** The branches of a line of Cobertura, as in {@code 50% (1/2)}. */
        private static final Pattern CONDITIONS = Pattern.compile("[0-9.]+% \\((\\d{1,9})/(\\d{1,9})\\)");

        /** What stands between the names of a JaCoCo file: a character that no XML holds, so that no two lists of names give one text. */
        private static final String BETWEEN_NAMES = "\0";

        private final CoverageReports into;
        private final int maxDepth;
        private final Deque<String> open = new ArrayDeque<>();
        /** The name of the JaCoCo report and of each group that is open. */
        private final List<String> modules = new ArrayList<>();
        private long at;
        private boolean jacoco;
        /** The package of JaCoCo, or the folder of the sources of Cobertura, that the files are in. */
        private String folder = "";
        private @Nullable StringBuilder source;
        private @Nullable String file;

        void event(XMLStreamReader xml, int event) {
            at = xml.getLocation() == null ? at : xml.getLocation().getLineNumber();
            switch (event) {
                case XMLStreamReader.ENTITY_REFERENCE -> throw new ReportFormatException(Problem.MALFORMED_XML, at);
                case XMLStreamReader.START_ELEMENT -> start(xml);
                case XMLStreamReader.END_ELEMENT -> end();
                case XMLStreamReader.CHARACTERS, XMLStreamReader.CDATA -> {
                    if (source != null) {
                        source.append(xml.getText());
                    }
                }
                default -> {
                    // the document type, comments and processing instructions measure nothing
                }
            }
        }

        private void start(XMLStreamReader xml) {
            String name = xml.getLocalName();
            open.push(name);
            XmlParts.requireDepth(open.size(), maxDepth, at);
            if (open.size() == 1) {
                jacoco = "report".equals(name);
                if (!jacoco && !"coverage".equals(name)) {
                    throw new ReportFormatException(Problem.NOT_COVERAGE, at);
                }
                if (jacoco) {
                    modules.add(Objects.requireNonNullElse(XmlParts.attribute(xml, "name"), ""));
                }
            } else if (jacoco) {
                ofJacoco(xml, name);
            } else {
                ofCobertura(xml, name);
            }
        }

        private void ofJacoco(XMLStreamReader xml, String name) {
            switch (name) {
                case "group" -> modules.add(Objects.requireNonNullElse(XmlParts.attribute(xml, "name"), ""));
                case "package" -> folder = required(xml, "name");
                case "sourcefile" -> file = "jacoco:" + String.join(BETWEEN_NAMES, modules) + BETWEEN_NAMES + folder + "/" + required(xml, "name");
                case "line" -> {
                    String of = requireFile();
                    int number = number(xml, "nr");
                    into.line(of, number, number(xml, "ci") > 0);
                    int ran = number(xml, "cb");
                    long total = (long) ran + number(xml, "mb");
                    if (total > 0) {
                        into.branches(of, number, total, ran);
                    }
                }
                default -> {
                    // the classes, methods and counters say the same in other sums
                }
            }
        }

        private void ofCobertura(XMLStreamReader xml, String name) {
            switch (name) {
                case "source" -> source = folder.isEmpty() ? new StringBuilder() : null;
                case "class" -> file = "xml:" + folder + "/" + required(xml, "filename").replace('\\', '/');
                case "line" -> {
                    String of = requireFile();
                    int number = number(xml, "number");
                    into.line(of, number, number(xml, "hits") > 0);
                    if ("true".equals(XmlParts.attribute(xml, "branch"))) {
                        Matcher conditions = CONDITIONS.matcher(required(xml, "condition-coverage"));
                        if (!conditions.lookingAt()) {
                            throw bad();
                        }
                        long ran = Long.parseLong(conditions.group(1));
                        long total = Long.parseLong(conditions.group(2));
                        if (ran > total) {
                            throw bad();
                        }
                        into.branches(of, number, total, ran);
                    }
                }
                default -> {
                    // the rates are counted anew
                }
            }
        }

        private void end() {
            String name = open.pop();
            if (jacoco && "group".equals(name)) {
                modules.removeLast();
            } else if (source != null && "source".equals(name)) {
                folder = source.toString().strip().replace('\\', '/');
                source = null;
            } else if ("sourcefile".equals(name) || "class".equals(name)) {
                file = null;
            }
        }

        private String requireFile() {
            if (file == null) {
                throw bad();
            }
            return file;
        }

        private String required(XMLStreamReader xml, String attribute) {
            String value = XmlParts.attribute(xml, attribute);
            if (value == null) {
                throw bad();
            }
            return value;
        }

        /** A count or the number of a line. */
        private int number(XMLStreamReader xml, String attribute) {
            try {
                long value = Long.parseLong(required(xml, attribute));
                if (value < 0) {
                    throw bad();
                }
                return Math.clamp(value, 0, Integer.MAX_VALUE);
            } catch (NumberFormatException noNumber) {
                throw bad();
            }
        }

        private ReportFormatException bad() {
            return new ReportFormatException(Problem.BAD_COVERAGE, at);
        }
    }
}
