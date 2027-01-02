// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

/**
 * The words that a program itself puts into the arguments of its messages, kept so that a reader can get them in an own language. The program writes an argument with
 * {@link #text}, in the language of its logs; {@link #match} reads such an argument back into the key of the phrase and the values that stand in it, so the words that are
 * recognized are the words that are written. A value of a user, a name, a path or an identifier that must be typed as it is, is no phrase.
 */
public final class PhraseCatalog {

    /** A place of a format: {@code {0}}, {@code {1}}, and so on. */
    private static final Pattern PLACE = Pattern.compile("\\{(\\d+)}");

    /**
     * One phrase.
     *
     * @param key the key of its text, such as a key of a message bundle
     * @param format its words, with {@code {0}}, {@code {1}} and so on where a value stands, in that order
     * @param scopes the kinds of message, such as error codes, whose arguments may be this phrase
     */
    public record Phrase(String key, String format, Set<String> scopes) {
        /**
         * Keeps an unchangeable copy of the scopes.
         *
         * @throws IllegalArgumentException when the places of the format are not numbered from 0 on in their order
         */
        public Phrase {
            Objects.requireNonNull(key, "key");
            Matcher place = PLACE.matcher(format);
            for (int next = 0; place.find(); next++) {
                if (!place.group(1).equals(Integer.toString(next))) {
                    throw new IllegalArgumentException("the places of a phrase are {0}, {1} and so on in their order: " + format);
                }
            }
            scopes = Set.copyOf(scopes);
        }
    }

    /**
     * A phrase that was recognized.
     *
     * @param key the key of its text
     * @param arguments the values that stand in it
     */
    public record Match(String key, List<String> arguments) {
        /** Keeps an unchangeable copy of the arguments. */
        public Match {
            arguments = List.copyOf(arguments);
        }
    }

    private record Recognizer(Phrase phrase, Pattern pattern) {
        boolean holes() {
            return pattern.matcher("").groupCount() > 0;
        }
    }

    private final Map<String, Phrase> byKey = new HashMap<>();
    private final List<Recognizer> byPrecedence;

    /**
     * A catalog of the phrases. An argument that several phrases fit is read as the closest one: a phrase without a value before one with values; of those with values the
     * joining phrase, which holds two others, first; then the one with more words, and then the one given first.
     *
     * @param phrases the phrases
     * @param joiningKey the key of the phrase that joins two, or {@code null} when there is none
     * @throws IllegalArgumentException when two phrases have one key, or no phrase has the joining key
     */
    public PhraseCatalog(List<Phrase> phrases, @Nullable String joiningKey) {
        List<Recognizer> recognizers = new ArrayList<>();
        for (Phrase phrase : phrases) {
            if (byKey.put(phrase.key(), phrase) != null) {
                throw new IllegalArgumentException("two phrases have the key " + phrase.key());
            }
            String[] words = PLACE.split(phrase.format(), -1);
            recognizers.add(new Recognizer(phrase, Pattern.compile(String.join("(.*)", Arrays.stream(words).map(Pattern::quote).toList()), Pattern.DOTALL)));
        }
        if (joiningKey != null && !byKey.containsKey(joiningKey)) {
            throw new IllegalArgumentException("no phrase has the joining key " + joiningKey);
        }
        recognizers.sort(Comparator.comparing(Recognizer::holes)
                .thenComparing(recognizer -> !recognizer.phrase().key().equals(joiningKey))
                .thenComparing(recognizer -> recognizer.phrase().format().length(), Comparator.reverseOrder()));
        byPrecedence = List.copyOf(recognizers);
    }

    /**
     * The words of a phrase with the values in its places. The places are filled in one pass, so a value that holds a place such as {@code {0}} stays as it is; a place
     * without a value stays too.
     *
     * @param key the key of the phrase
     * @param values the values
     * @return the words
     * @throws IllegalArgumentException when no phrase has the key
     */
    public String text(String key, Object... values) {
        Phrase phrase = byKey.get(key);
        if (phrase == null) {
            throw new IllegalArgumentException("no phrase has the key " + key);
        }
        return PLACE.matcher(phrase.format()).replaceAll(place -> {
            // the places are numbered from 0 on, so the number is small
            int index = Integer.parseInt(place.group(1));
            return Matcher.quoteReplacement(index < values.length ? String.valueOf(values[index]) : place.group());
        });
    }

    /**
     * The phrase that an argument is, among those of a scope.
     *
     * @param scope the kind of message the argument belongs to
     * @param argument the argument
     * @return the phrase and its values, empty when the argument is none of them
     * @throws NullPointerException when {@code scope} or {@code argument} is {@code null}
     */
    public Optional<Match> match(String scope, String argument) {
        Objects.requireNonNull(scope, "scope");
        for (Recognizer recognizer : byPrecedence) {
            if (recognizer.phrase().scopes().contains(scope)) {
                Matcher matcher = recognizer.pattern().matcher(argument);
                if (matcher.matches()) {
                    return Optional.of(new Match(recognizer.phrase().key(), IntStream.rangeClosed(1, matcher.groupCount()).mapToObj(matcher::group).toList()));
                }
            }
        }
        return Optional.empty();
    }
}
