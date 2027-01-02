// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.util.List;
import java.util.Objects;

/**
 * The one text that Windows takes as the command line of a process, made from the words of a command. The words are quoted by the rules of {@code CommandLineToArgvW}, by which
 * the started program takes the text apart again.
 */
public final class WindowsCommandLine {

    private WindowsCommandLine() {
    }

    /**
     * The command line of these words, the program first.
     *
     * @param command the program and its arguments
     * @return the command line text
     * @throws NullPointerException when {@code command} or a word is null
     * @throws IllegalArgumentException if there is no word, or a word holds a NUL character, which would end the text there
     */
    public static String of(List<String> command) {
        Objects.requireNonNull(command, "command");
        if (command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < command.size(); i++) {
            String argument = Objects.requireNonNull(command.get(i), "command argument");
            if (argument.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("command argument must not contain NUL characters");
            }
            if (i > 0) {
                out.append(' ');
            }
            append(out, argument);
        }
        return out.toString();
    }

    private static void append(StringBuilder out, String argument) {
        if (!needsQuoting(argument)) {
            out.append(argument);
            return;
        }
        out.append('"');
        int backslashes = 0;
        for (int i = 0; i < argument.length(); i++) {
            char c = argument.charAt(i);
            if (c == '\\') {
                backslashes++;
            } else if (c == '"') {
                out.repeat("\\", backslashes * 2 + 1);
                out.append('"');
                backslashes = 0;
            } else {
                out.repeat("\\", backslashes);
                out.append(c);
                backslashes = 0;
            }
        }
        out.repeat("\\", backslashes * 2);
        out.append('"');
    }

    private static boolean needsQuoting(String argument) {
        return argument.isEmpty() || argument.indexOf(' ') >= 0 || argument.indexOf('\t') >= 0 || argument.indexOf('"') >= 0;
    }
}
