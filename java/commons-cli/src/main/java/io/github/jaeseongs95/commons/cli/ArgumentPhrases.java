// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.Locale;

/** The words that a program puts itself into the arguments of a message, which a reader gets in the own language. A value of a person, a name or a path is no phrase. */
@FunctionalInterface
public interface ArgumentPhrases {

    /**
     * An argument of the text of a refusal as the reader gets it.
     *
     * @param code the name of the reason of the refusal
     * @param argument the argument
     * @param locale the language of the reader
     * @return the words in that language, or the argument as it is when it is no phrase of the program
     */
    String phrase(String code, String argument, Locale locale);

    /**
     * For a program that puts no words of its own into arguments.
     *
     * @return phrases that give every argument as it is
     */
    static ArgumentPhrases none() {
        return (_, argument, _) -> argument;
    }
}
