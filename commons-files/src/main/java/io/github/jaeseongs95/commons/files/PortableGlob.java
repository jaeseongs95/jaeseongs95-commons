// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.jspecify.annotations.Nullable;

/**
 * A glob over portable paths ({@code PortablePath.text()}: names joined by {@code /}), matched as text, so the answer is the same on every operating system. The default
 * file system's {@link java.nio.file.PathMatcher} is not used for this: it reads a path in the syntax of the machine it runs on (a {@code \} is a separator on one, an escape on
 * another, and its case rule is that of the platform's path class), so one pattern would mean different things on different machines.
 *
 * <p>The syntax is that of {@link java.nio.file.FileSystem#getPathMatcher} with {@code glob:}, with {@code /} as the one name separator: {@code *} matches any run of characters
 * inside one name, {@code **} matches across names (also {@code /}), {@code ?} one character of a name, {@code [abc]}, {@code [a-z]} and {@code [!a-z]} one character of a class,
 * {@code {a,b}} either alternative (groups do not nest), and {@code \} makes the next character literal. The whole text has to match. As in the JDK, {@code **}{@code /x} needs a
 * {@code /} before {@code x}, so it does not match {@code x} at the top. A backslash is an escape here and never a separator: pattern text written for another platform is converted
 * first ({@link PathText#slashed(String)}).
 *
 * <p>The match is case-sensitive unless {@code ignoreCase} is asked; whether a folder's file system folds case is {@link CaseSensitivity}'s question and the caller passes the answer.
 */
public final class PortableGlob {
    private static final String REGEX_META = ".^$+{[]|()";
    private static final String GLOB_META = "\\*?[{";
    private static final char EOL = 0;

    private final String glob;
    private final boolean ignoreCase;
    private final Pattern pattern;

    private PortableGlob(String glob, boolean ignoreCase, Pattern pattern) {
        this.glob = glob;
        this.ignoreCase = ignoreCase;
        this.pattern = pattern;
    }

    /**
     * Compiles a case-sensitive glob pattern.
     *
     * @param glob the glob expression
     * @return the compiled {@code PortableGlob}
     * @throws PatternSyntaxException when the glob is malformed
     */
    public static PortableGlob compile(String glob) {
        return compile(glob, false);
    }

    /**
     * Compiles a glob pattern with the requested case-matching behavior.
     *
     * @param glob the glob expression
     * @param ignoreCase whether names that differ by case only match each other (Unicode simple case folding)
     * @return the compiled {@code PortableGlob}
     * @throws PatternSyntaxException when the glob is malformed (an escape with nothing after it, an unclosed class or group, a nested group, a {@code /} or a bad range in a class)
     */
    public static PortableGlob compile(String glob, boolean ignoreCase) {
        Objects.requireNonNull(glob, "glob");
        int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        return new PortableGlob(glob, ignoreCase, Pattern.compile(toRegex(glob), flags));
    }

    /**
     * Compiles a case-sensitive glob matching everything below the folders matched by {@code folder}.
     *
     * @param folder the folder glob prefix
     * @return the compiled {@code PortableGlob} for {@code folder + "/**"}
     * @throws NullPointerException when {@code folder} is {@code null}
     * @throws PatternSyntaxException when the resulting glob is malformed
     */
    public static PortableGlob below(String folder) {
        Objects.requireNonNull(folder, "folder");
        return compile(folder + "/**");
    }

    /**
     * Returns whether the whole text matches. The text is a portable path ({@code a/b/c}); no other separator is read.
     *
     * @param portablePath the portable path text to test
     * @return {@code true} when {@code portablePath} matches this glob
     */
    public boolean matches(String portablePath) {
        return pattern.matcher(portablePath).matches();
    }

    /**
     * Returns whether this glob ignores character case when matching.
     *
     * @return {@code true} when matching is case-insensitive
     */
    public boolean ignoresCase() {
        return ignoreCase;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof PortableGlob that && glob.equals(that.glob) && ignoreCase == that.ignoreCase;
    }

    @Override
    public int hashCode() {
        return Objects.hash(glob, ignoreCase);
    }

    @Override
    public String toString() {
        return (ignoreCase ? "glob(ignoreCase):" : "glob:") + glob;
    }

    private static String toRegex(String glob) {
        StringBuilder regex = new StringBuilder("^");
        boolean inGroup = false;
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i++);
            switch (c) {
                case '\\' -> {
                    if (i == glob.length()) {
                        throw new PatternSyntaxException("No character to escape", glob, i - 1);
                    }
                    char next = glob.charAt(i++);
                    if (GLOB_META.indexOf(next) >= 0 || REGEX_META.indexOf(next) >= 0) {
                        regex.append('\\');
                    }
                    regex.append(next);
                }
                case '[' -> i = appendClass(glob, i, regex);
                case '{' -> {
                    if (inGroup) {
                        throw new PatternSyntaxException("Cannot nest groups", glob, i - 1);
                    }
                    regex.append("(?:(?:");
                    inGroup = true;
                }
                case '}' -> {
                    if (inGroup) {
                        regex.append("))");
                        inGroup = false;
                    } else {
                        regex.append("\\}");
                    }
                }
                case ',' -> regex.append(inGroup ? ")|(?:" : ",");
                case '*' -> {
                    if (i < glob.length() && glob.charAt(i) == '*') {
                        regex.append(".*");
                        i++;
                    } else {
                        regex.append("[^/]*");
                    }
                }
                case '?' -> regex.append("[^/]");
                default -> {
                    if (REGEX_META.indexOf(c) >= 0) {
                        regex.append('\\');
                    }
                    regex.append(c);
                }
            }
        }
        if (inGroup) {
            throw new PatternSyntaxException("Missing '}'", glob, glob.length() - 1);
        }
        return regex.append('$').toString();
    }

    /** Appends the class that starts at {@code i} (just after the {@code [}) and returns the index after its {@code ]}. */
    private static int appendClass(String glob, int start, StringBuilder regex) {
        int i = start;
        regex.append("[[^/]&&[");
        if (peek(glob, i) == '^') {
            regex.append("\\^");
            i++;
        } else {
            if (peek(glob, i) == '!') {
                regex.append('^');
                i++;
            }
            if (peek(glob, i) == '-') {
                regex.append('-');
                i++;
            }
        }
        boolean hasRangeStart = false;
        char last = 0;
        char c = EOL;
        while (i < glob.length()) {
            c = glob.charAt(i++);
            if (c == ']') {
                break;
            }
            if (c == '/') {
                throw new PatternSyntaxException("Explicit 'name separator' in class", glob, i - 1);
            }
            appendClassChar(glob, i, c, regex);
            if (c == '-') {
                if (!hasRangeStart) {
                    throw new PatternSyntaxException("Invalid range", glob, i - 1);
                }
                c = i < glob.length() ? glob.charAt(i++) : EOL;
                if (c == EOL || c == ']') {
                    break;
                }
                if (c == '/') {
                    throw new PatternSyntaxException("Explicit 'name separator' in class", glob, i - 1);
                }
                if (c < last) {
                    throw new PatternSyntaxException("Invalid range", glob, i - 3);
                }
                appendClassChar(glob, i, c, regex);
                hasRangeStart = false;
            } else {
                hasRangeStart = true;
                last = c;
            }
        }
        if (c != ']') {
            throw new PatternSyntaxException("Missing ']'", glob, i - 1);
        }
        regex.append("]]");
        return i;
    }

    private static void appendClassChar(String glob, int nextIndex, char c, StringBuilder regex) {
        if (c == '\\' || c == '[' || c == '&' && peek(glob, nextIndex) == '&') {
            regex.append('\\');
        }
        regex.append(c);
    }

    private static char peek(String text, int index) {
        return index < text.length() ? text.charAt(index) : EOL;
    }
}
