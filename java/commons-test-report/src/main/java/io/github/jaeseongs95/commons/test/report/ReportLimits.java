// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

/**
 * What reading one file may cost, given by the caller: whatever the file holds, it costs at most these bytes and levels, and a file that goes past one is refused, never
 * read half way. No text, line or name of a file has a limit of its own.
 *
 * @param maxExpandedBytes the most bytes of the content of one file, expanded when it is compressed; {@link Long#MAX_VALUE} for none
 * @param maxXmlDepth the most levels of elements of an XML file
 * @param maxJsonDepth the most levels of objects and arrays of one line of a file of JSON lines, for a reader of such lines
 */
public record ReportLimits(long maxExpandedBytes, int maxXmlDepth, int maxJsonDepth) {

    /**
     * The limits of a file.
     *
     * @throws IllegalArgumentException when a limit is less than one
     */
    public ReportLimits {
        if (maxExpandedBytes < 1 || maxXmlDepth < 1 || maxJsonDepth < 1) {
            throw new IllegalArgumentException("the limits of a file must be positive");
        }
    }
}
