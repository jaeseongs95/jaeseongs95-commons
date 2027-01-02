// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.process.ServiceFileText;

/**
 * The configuration of a WinSW 2 service: the file {@code <id>.xml} beside the wrapper {@code <id>.exe}
 * (<a href="https://github.com/winsw/winsw/blob/v2.12.0/docs/xml-config-file.md">WinSW XML configuration</a>). The service starts with the host, its logs are rolled by
 * size, and it is restarted after a failure. The account it runs as is not set here but with {@link WindowsServices#configureAccount}. Every value is written as XML text;
 * paths are as the caller gives them, so a program and a log folder have backslashes.
 *
 * @param comment the text of the comment at the start, which holds no {@code --}
 * @param id the name of the service
 * @param name the name that Windows shows
 * @param description what it is
 * @param executable the program
 * @param arguments its arguments, as one command line
 * @param logFolder where its logs go
 * @param logSizeKilobytes the size at which a log is rolled
 * @param logFilesKept how many rolled logs are kept
 * @param restartDelays how long it waits before the first, second and later restarts; whole seconds
 * @param resetFailure after how long without a failure the count starts again; whole seconds
 */
public record WinswConfig(String comment, String id, String name, String description, String executable, String arguments, String logFolder, int logSizeKilobytes,
        int logFilesKept, List<Duration> restartDelays, Duration resetFailure) {

    /**
     * Checks and copies.
     *
     * @throws NullPointerException when a part is {@code null}
     * @throws IllegalArgumentException when a value holds a control character, the comment holds {@code --}, the id is no service name, a number is not positive or a time
     *     is not whole seconds
     */
    public WinswConfig {
        ServiceFileText.xmlText(comment);
        if (comment.contains("--")) {
            throw new IllegalArgumentException("A comment of XML holds no two hyphens in a row");
        }
        ServiceNames.require(id);
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(executable, "executable");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(logFolder, "logFolder");
        if (logSizeKilobytes <= 0 || logFilesKept <= 0) {
            throw new IllegalArgumentException("The size of a log and the number of kept logs are positive");
        }
        restartDelays = List.copyOf(restartDelays);
        if (restartDelays.stream().anyMatch(delay -> delay.isNegative() || delay.getNano() != 0)) {
            throw new IllegalArgumentException("A restart delay is whole seconds");
        }
        if (resetFailure.isNegative() || resetFailure.isZero() || resetFailure.getNano() != 0) {
            throw new IllegalArgumentException("The time that resets the failures is whole seconds: " + resetFailure);
        }
    }

    /**
     * The configuration.
     *
     * @return its text, with {@code \n} as the line end, to be written as UTF-8
     * @throws IllegalArgumentException when a value holds a control character
     */
    public String xml() {
        StringBuilder xml = new StringBuilder();
        line(xml, "<!-- " + comment + " -->");
        line(xml, "<service>");
        element(xml, "id", id);
        element(xml, "name", name);
        element(xml, "description", description);
        element(xml, "executable", executable);
        element(xml, "arguments", arguments);
        element(xml, "startmode", "Automatic");
        element(xml, "logpath", logFolder);
        line(xml, "  <log mode=\"roll-by-size\">");
        line(xml, "    <sizeThreshold>" + logSizeKilobytes + "</sizeThreshold>");
        line(xml, "    <keepFiles>" + logFilesKept + "</keepFiles>");
        line(xml, "  </log>");
        restartDelays.forEach(delay -> line(xml, "  <onfailure action=\"restart\" delay=\"" + delay.toSeconds() + " sec\"/>"));
        element(xml, "resetfailure", inLargestUnit(resetFailure));
        line(xml, "</service>");
        return xml.toString();
    }

    private static String inLargestUnit(Duration time) {
        long seconds = time.toSeconds();
        if (seconds % 86_400 == 0) {
            return seconds / 86_400 + " day";
        }
        if (seconds % 3600 == 0) {
            return seconds / 3600 + " hour";
        }
        return seconds % 60 == 0 ? seconds / 60 + " min" : seconds + " sec";
    }

    private static void element(StringBuilder xml, String element, String value) {
        line(xml, "  <" + element + ">" + ServiceFileText.xmlText(value) + "</" + element + ">");
    }

    private static void line(StringBuilder text, String line) {
        text.append(line).append('\n');
    }
}
