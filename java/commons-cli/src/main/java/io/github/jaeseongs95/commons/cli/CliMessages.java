// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Every text a person sees. A key is looked up in the bundles of the program first and then in the bundle of this module, so a program states only what it says differently.
 */
public class CliMessages {

    /** The texts of the frame, which name no program. */
    private static final MessageSource COMMON = bundles(List.of("io/github/jaeseongs95/commons/cli/messages"));

    private final MessageSource messageSource;
    /** The language of the texts; none for the one of the process and its thread. */
    private final @Nullable Locale language;
    private final ArgumentPhrases phrases;

    CliMessages(MessageSource messageSource, @Nullable Locale language, ArgumentPhrases phrases) {
        this.messageSource = messageSource;
        this.language = language;
        this.phrases = Objects.requireNonNull(phrases, "phrases");
    }

    /**
     * The same messages in the language of another process.
     *
     * @param other the language
     * @return the messages
     */
    public CliMessages in(Locale other) {
        return new CliMessages(messageSource, other, phrases);
    }

    /**
     * The messages of a program that runs before, or without, its application context ({@link CliHelp}, {@link StandaloneCommand}): its bundles read as Spring Boot reads
     * {@code spring.messages.*} for such a program (UTF-8, no fallback to the locale of the machine).
     *
     * @param basenames the base names of the bundles of the program, in the order of {@code spring.messages.basename}
     * @param phrases the words the program puts into arguments
     * @return the messages
     */
    public static CliMessages of(List<String> basenames, ArgumentPhrases phrases) {
        return new CliMessages(bundles(basenames), null, phrases);
    }

    private static MessageSource bundles(List<String> basenames) {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasenames(basenames.toArray(String[]::new));
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }

    /**
     * The text of a key.
     *
     * @param key the key
     * @param arguments the parameters of the text
     * @return the text
     * @throws org.springframework.context.NoSuchMessageException when neither the program nor this module has the key
     */
    public String get(String key, String... arguments) {
        Locale locale = locale();
        String text = messageSource.getMessage(key, arguments, null, locale);
        return text != null ? text : COMMON.getMessage(key, arguments, locale);
    }

    private Locale locale() {
        return language == null ? LocaleContextHolder.getLocale() : language;
    }

    /**
     * An argument of the text of a refusal as the reader gets it ({@link ArgumentPhrases}).
     *
     * @param code the name of the reason of the refusal
     * @param argument the argument
     * @return the argument in the language of the texts
     */
    public String argument(String code, String argument) {
        return phrases.phrase(code, argument, locale());
    }
}
