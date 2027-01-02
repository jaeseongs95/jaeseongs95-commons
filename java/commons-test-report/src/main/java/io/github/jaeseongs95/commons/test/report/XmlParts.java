// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.io.CharConversionException;
import java.nio.charset.CharacterCodingException;
import java.util.Objects;

import javax.xml.stream.XMLStreamReader;

import io.github.jaeseongs95.commons.test.report.ReportFormatException.Problem;
import org.jspecify.annotations.Nullable;

/** What the XML readers of this package share, on top of the readers of {@code XmlReaders}. */
final class XmlParts {

    private XmlParts() {
    }

    /** Refuses an element that is nested too deep. */
    static void requireDepth(int depth, int maxDepth, long line) {
        if (depth > maxDepth) {
            throw new ReportFormatException(Problem.TOO_DEEP, line);
        }
    }

    /** A limit or a refusal of a lower layer passes as it is; anything else is a problem of the XML, with no text of the cause. */
    static ReportFormatException refusal(Throwable thrown, long line) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            if (t instanceof ReportFormatException own) {
                return own;
            }
            if (t instanceof CharacterCodingException || t instanceof CharConversionException) {
                return new ReportFormatException(Problem.BAD_ENCODING, line);
            }
        }
        return new ReportFormatException(Problem.MALFORMED_XML, line);
    }

    /** The value of the attribute of that local name, or null. */
    static @Nullable String attribute(XMLStreamReader xml, String name) {
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            if (Objects.equals(name, xml.getAttributeLocalName(i))) {
                return xml.getAttributeValue(i);
            }
        }
        return null;
    }
}
