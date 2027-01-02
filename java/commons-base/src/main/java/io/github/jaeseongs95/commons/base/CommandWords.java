// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.List;

/**
 * The words of a command line as the program got them: {@code --} ends the options, and every word after it is an operand,
 * whatever it looks like. For what looks at a command line before it is parsed.
 */
public final class CommandWords {

    private static final String END_OF_OPTIONS = "--";

    private CommandWords() {
    }

    /**
     * Returns the words in front of {@code --}, which alone can be options; every word where there is no {@code --}.
     *
     * @param words the words of the command line
     * @return the words, unmodifiable
     * @throws NullPointerException when {@code words} or one of them is {@code null}
     */
    public static List<String> beforeEndOfOptions(String... words) {
        List<String> all = List.of(words);
        int end = all.indexOf(END_OF_OPTIONS);
        return end < 0 ? all : all.subList(0, end);
    }

    /**
     * Returns the operands in their order: the words in front of {@code --} that begin with no {@code --}, and every word after it.
     *
     * @param words the words of the command line
     * @return the operands, unmodifiable
     * @throws NullPointerException when {@code words} or one of them is {@code null}
     */
    public static List<String> operands(String... words) {
        List<String> front = beforeEndOfOptions(words);
        List<String> operands = new ArrayList<>();
        for (String word : front) {
            if (!word.startsWith(END_OF_OPTIONS)) {
                operands.add(word);
            }
        }
        if (front.size() < words.length) {
            operands.addAll(List.of(words).subList(front.size() + 1, words.length));
        }
        return List.copyOf(operands);
    }
}
