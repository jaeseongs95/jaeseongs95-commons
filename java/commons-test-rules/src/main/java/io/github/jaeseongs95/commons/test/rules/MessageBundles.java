// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Rules of message bundles in two languages. A bundle is a map from key to sentence; {@link #load} reads a properties file, and a
 * build reads texts of another format itself.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessageBundles {

    /** A number of two digits or more, but not one before the Korean word for a base of numbers. */
    private static final Pattern NUMBERS = Pattern.compile("(?<!\\d)\\d{2,}(?![\\d\\uc9c4])");
    /** A code in upper case, such as a state or an error code. */
    private static final Pattern CODES = Pattern.compile("\\b[A-Z][A-Z_]{3,}\\b");
    private static final Pattern ARGUMENT = Pattern.compile("\\{\\d");
    private static final Pattern QUOTES = Pattern.compile("'+");
    /** A dotted name in a source, as a whole key may be written there. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_-]+)+");
    /** A text that ends with a dot or with a placeholder after a dot: the prefix a key is built from. */
    private static final Pattern PREFIX =
            Pattern.compile("['\"`]([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)*\\.)(?:['\"]|\\$\\{)");
    /** A string or template text of a script (group 1) or one of its comments. */
    private static final Pattern SCRIPT_TEXT_OR_COMMENT = Pattern.compile(
            "(\"[^\"\\\\\\n]*+(?:\\\\.[^\"\\\\\\n]*+)*+\"|'[^'\\\\\\n]*+(?:\\\\.[^'\\\\\\n]*+)*+'"
                    + "|`[^`\\\\]*+(?:\\\\.[^`\\\\]*+)*+`)|//[^\\n]*|/\\*(?s:.*?)\\*/");

    /**
     * The entries of a properties file in UTF-8.
     *
     * @param file the file
     * @return the sentences by key, sorted
     * @throws UncheckedIOException when the file cannot be read
     */
    public static Map<String, String> load(Path file) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> sentences = new TreeMap<>();
        properties.stringPropertyNames().forEach(key -> sentences.put(key, properties.getProperty(key)));
        return sentences;
    }

    /**
     * The keys that only one of the two bundles has.
     *
     * @param first  one language
     * @param second the other
     * @return one text per key
     * @throws IllegalArgumentException when a bundle is empty
     */
    public static List<String> keyDifferences(Map<String, String> first, Map<String, String> second) {
        required(first);
        required(second);
        return Stream.concat(
                new TreeSet<>(first.keySet()).stream().filter(key -> !second.containsKey(key)).map(key -> key + ": only in the first"),
                new TreeSet<>(second.keySet()).stream().filter(key -> !first.containsKey(key)).map(key -> key + ": only in the second"))
                .toList();
    }

    /**
     * The sentences whose quotes are not written as they are read: a sentence without an argument is shown as it is written, so
     * it holds no doubled quote; one with an argument is a {@code MessageFormat} pattern, so every quote in it is doubled.
     *
     * @param sentences the bundle
     * @return one text per sentence, as {@code key=sentence}
     * @throws IllegalArgumentException when the bundle is empty
     */
    public static List<String> quoteProblems(Map<String, String> sentences) {
        required(sentences);
        return new TreeMap<>(sentences).entrySet().stream().filter(entry -> {
            int wrongRest = ARGUMENT.matcher(entry.getValue()).find() ? 1 : 0;
            return QUOTES.matcher(entry.getValue()).results().anyMatch(quotes -> quotes.group().length() % 2 == wrongRest);
        }).map(entry -> entry.getKey() + "=" + entry.getValue()).toList();
    }

    /**
     * The keys of which the two languages do not name the same things: the same numbers of two digits or more, the same codes in
     * upper case and the same matches of each further pattern, such as the names of commands. Keys that only one bundle has are
     * not compared; see {@link #keyDifferences}.
     *
     * @param first  one language
     * @param second the other
     * @param also   further patterns of names that are not translated
     * @return one text per key and pattern
     * @throws IllegalArgumentException when a bundle is empty
     */
    public static List<String> tokenDifferences(Map<String, String> first, Map<String, String> second, Pattern... also) {
        required(first);
        required(second);
        List<Pattern> patterns = Stream.concat(Stream.of(NUMBERS, CODES), Stream.of(also)).toList();
        List<String> differences = new ArrayList<>();
        new TreeMap<>(first).forEach((key, sentence) -> {
            String other = second.get(key);
            if (other == null) {
                return;
            }
            for (Pattern pattern : patterns) {
                Set<String> one = matches(pattern, sentence);
                Set<String> two = matches(pattern, other);
                if (!one.equals(two)) {
                    differences.add(key + " " + pattern.pattern() + " first " + one + " second " + two);
                }
            }
        });
        return differences;
    }

    /**
     * The keys that no source names: not the whole key, not a prefix that a text of a source ends with (a dot, or a placeholder
     * after a dot), and not the table of which a key is a value. Comments of the sources name nothing.
     *
     * @param keys        the keys of the bundles
     * @param sourceRoots folders or files of Java and script sources
     * @param tables      the prefixes, without the last dot, under which the sources build keys from values of a closed set
     * @return the keys, sorted
     * @throws IllegalArgumentException when there is no key or the roots hold no source
     */
    public static List<String> orphanKeys(Set<String> keys, List<Path> sourceRoots, Set<String> tables) {
        if (keys.isEmpty()) {
            throw new IllegalArgumentException("no key to look for");
        }
        Set<String> named = new TreeSet<>();
        Set<String> prefixes = new TreeSet<>();
        for (Path file : SourceFiles.required(SourceFiles.under(sourceRoots, ".java", ".js", ".jsx", ".ts", ".tsx"), sourceRoots)) {
            String source = code(file.toString(), SourceFiles.read(file));
            NAME.matcher(source).results().map(MatchResult::group).forEach(named::add);
            prefixes.addAll(PREFIX.matcher(source).results().map(found -> found.group(1)).collect(Collectors.toSet()));
        }
        return new TreeSet<>(keys).stream().filter(key -> !named.contains(key) && prefixes.stream().noneMatch(key::startsWith)
                && !tables.contains(key.substring(0, Math.max(0, key.lastIndexOf('.'))))).toList();
    }

    /** The source without its comments. */
    private static String code(String file, String source) {
        Pattern pattern = file.endsWith(".java") ? CodingScan.LEXEME : SCRIPT_TEXT_OR_COMMENT;
        return pattern.matcher(source).replaceAll(found -> {
            String lexeme = found.group();
            return Matcher.quoteReplacement(lexeme.startsWith("//") || lexeme.startsWith("/*") ? " " : lexeme);
        });
    }

    private static Set<String> matches(Pattern pattern, String sentence) {
        return pattern.matcher(sentence).results().map(MatchResult::group).collect(Collectors.toCollection(TreeSet::new));
    }

    private static void required(Map<String, String> sentences) {
        if (sentences.isEmpty()) {
            throw new IllegalArgumentException("no sentence to check");
        }
    }
}
