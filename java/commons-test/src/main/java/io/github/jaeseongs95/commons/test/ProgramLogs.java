// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** What the programs that a test ran wrote: the files that end in {@code .log} or {@code .out} below a folder. */
public final class ProgramLogs {
    private static final Pattern STACK_TRACE = Pattern.compile("(?m)^\\s+at [A-Za-z_$][\\w$./@<>-]*\\(.*\\)\\s*$|^Caused by: |Exception in thread ");

    private ProgramLogs() {
    }

    /**
     * Checks that no log below {@code folder} holds one of the secrets or a stack trace of Java: what a test had refused is an expected error, which a program tells without one.
     * The failure names the files, and for a trace its first line; it never shows a secret.
     *
     * @param folder where the logs are
     * @param secrets texts that no log may hold, at least one, none empty
     * @throws IOException if a file cannot be read
     * @throws AssertionError if there is no log at all, or one holds a secret or a stack trace
     * @throws IllegalArgumentException if there is no secret, or an empty one, which every text holds
     */
    public static void assertNoneOf(Path folder, Collection<String> secrets) throws IOException {
        if (secrets.isEmpty() || secrets.stream().anyMatch(String::isEmpty)) {
            throw new IllegalArgumentException("secrets to look for are at least one text, none of them empty");
        }
        List<Path> logs;
        try (Stream<Path> files = Files.walk(folder)) {
            logs = files.filter(Files::isRegularFile).filter(file -> file.toString().endsWith(".log") || file.toString().endsWith(".out")).sorted().toList();
        }
        assertFalse(logs.isEmpty(), () -> "there is no log below " + folder);
        List<String> withSecret = new ArrayList<>();
        List<String> withTrace = new ArrayList<>();
        for (Path log : logs) {
            // Bytes that are no UTF-8 become replacement characters: a program may write in the code page of the machine.
            String content = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
            if (secrets.stream().anyMatch(content::contains)) {
                withSecret.add(folder.relativize(log).toString());
            }
            Matcher found = STACK_TRACE.matcher(content);
            if (found.find()) {
                String line = found.group().strip();
                // the line of a trace that holds a secret is not shown
                withTrace.add(folder.relativize(log) + (secrets.stream().anyMatch(line::contains) ? "" : ": " + line));
            }
        }
        assertTrue(withSecret.isEmpty() && withTrace.isEmpty(), () -> "logs that hold a secret: " + withSecret + "; logs that hold a stack trace: " + withTrace);
    }
}
