// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.PatternSyntaxException;

import org.jspecify.annotations.Nullable;

/**
 * A glob over portable paths ({@code PortablePath.text()}: names joined by {@code /}), matched as text, so the answer is the same on every operating system. The default
 * file system's {@link java.nio.file.PathMatcher} is not used for this: it reads a path in the syntax of the machine it runs on (a {@code \} is a separator on one, an escape on
 * another, and its case rule is that of the platform's path class), so one pattern would mean different things on different machines.
 *
 * <p>The syntax is that of {@link java.nio.file.FileSystem#getPathMatcher} with {@code glob:}, with {@code /} as the one name separator: {@code *} matches any run of characters
 * inside one name (including line terminators), {@code **} matches across names (also {@code /} and line terminators), {@code ?} one character of a name, {@code [abc]},
 * {@code [a-z]} and {@code [!a-z]} one character of a class, {@code {a,b}} either alternative (groups do not nest), and {@code \} makes the next character literal. The whole text
 * has to match. As in the JDK, {@code **}{@code /x} needs a {@code /} before {@code x}, so it does not match {@code x} at the top. A backslash is an escape here and never a
 * separator: pattern text written for another platform is converted first ({@link PathText#slashed(String)}).
 *
 * <p>Matching uses a non-backtracking Thompson NFA simulation in {@code O(N * M)} worst-case time, avoiding catastrophic regex backtracking on repeated wildcards.
 *
 * <p>The match is case-sensitive unless {@code ignoreCase} is asked; whether a folder's file system folds case is {@link CaseSensitivity}'s question and the caller passes the answer.
 */
public final class PortableGlob {
    private static final char EOL = 0;

    private enum Kind {
        LITERAL,
        ANY_NAME_CHAR,
        CHAR_CLASS,
        STAR,
        DOUBLE_STAR,
        SPLIT,
        JUMP,
        MATCH
    }

    private record CharClass(char[] starts, char[] ends, boolean negated) {
        boolean matches(char c, boolean ignoreCase) {
            boolean found = false;
            for (int i = 0; i < starts.length; i++) {
                if (inRange(c, starts[i], ends[i], ignoreCase)) {
                    found = true;
                    break;
                }
            }
            return negated != found;
        }
    }

    private static final class Builder {
        final List<Kind> kinds = new ArrayList<>();
        final List<Character> chars = new ArrayList<>();
        final List<@Nullable CharClass> classes = new ArrayList<>();
        final List<int[]> targets = new ArrayList<>();

        int add(Kind kind, char ch, @Nullable CharClass charClass, int[] stateTargets) {
            int index = kinds.size();
            kinds.add(kind);
            chars.add(ch);
            classes.add(charClass);
            targets.add(stateTargets);
            return index;
        }
    }

    private final String glob;
    private final boolean ignoreCase;
    private final Kind[] kinds;
    private final char[] chars;
    private final @Nullable CharClass[] classes;
    private final int[][] targets;

    private PortableGlob(String glob, boolean ignoreCase, Builder builder) {
        this.glob = glob;
        this.ignoreCase = ignoreCase;
        int size = builder.kinds.size();
        this.kinds = builder.kinds.toArray(Kind[]::new);
        this.chars = new char[size];
        this.classes = builder.classes.toArray(CharClass[]::new);
        this.targets = builder.targets.toArray(int[][]::new);
        for (int i = 0; i < size; i++) {
            this.chars[i] = builder.chars.get(i);
        }
    }

    /**
     * Compiles a case-sensitive glob pattern.
     *
     * @param glob the glob expression
     * @return the compiled {@code PortableGlob}
     * @throws NullPointerException when {@code glob} is {@code null}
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
     * @throws NullPointerException when {@code glob} is {@code null}
     * @throws PatternSyntaxException when the glob is malformed (an escape with nothing after it, an unclosed class or group, a nested group, a {@code /} or a bad range in a class)
     */
    public static PortableGlob compile(String glob, boolean ignoreCase) {
        Objects.requireNonNull(glob, "glob");
        return new PortableGlob(glob, ignoreCase, build(glob));
    }

    /**
     * Compiles a case-sensitive glob matching everything below the folders matched by {@code folder}.
     *
     * @param folder the non-empty relative folder glob prefix (no leading, trailing, or doubled {@code /}, and no {@code .} or {@code ..} segments)
     * @return the compiled {@code PortableGlob} for {@code folder + "/**"}
     * @throws NullPointerException when {@code folder} is {@code null}
     * @throws IllegalArgumentException when {@code folder} is empty, starts or ends with {@code /}, contains {@code //}, or contains {@code .} or {@code ..} segments
     * @throws PatternSyntaxException when the resulting glob is malformed
     */
    public static PortableGlob below(String folder) {
        Objects.requireNonNull(folder, "folder");
        if (folder.isEmpty() || folder.startsWith("/") || folder.endsWith("/") || folder.contains("//")) {
            throw new IllegalArgumentException("folder must be a non-empty relative prefix without leading, trailing, or doubled '/': " + folder);
        }
        for (String segment : folder.split("/", -1)) {
            if (".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("folder must not contain '.' or '..' segments: " + folder);
            }
        }
        return compile(folder + "/**");
    }

    /**
     * Returns whether the whole text matches. The text is a portable path ({@code a/b/c}); no other separator is read.
     *
     * @param portablePath the portable path text to test
     * @return {@code true} when {@code portablePath} matches this glob
     * @throws NullPointerException when {@code portablePath} is {@code null}
     */
    public boolean matches(String portablePath) {
        Objects.requireNonNull(portablePath, "portablePath");
        int stateCount = kinds.length;
        boolean[] current = new boolean[stateCount];
        boolean[] next = new boolean[stateCount];
        current[0] = true;
        epsilonClosure(current);
        for (int pos = 0; pos < portablePath.length(); pos++) {
            char ch = portablePath.charAt(pos);
            boolean any = false;
            for (int s = 0; s < stateCount; s++) {
                if (!current[s]) {
                    continue;
                }
                switch (kinds[s]) {
                    case LITERAL -> {
                        if (charsEqual(ch, chars[s], ignoreCase)) {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case ANY_NAME_CHAR -> {
                        if (ch != '/') {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case CHAR_CLASS -> {
                        CharClass charClass = classes[s];
                        if (ch != '/' && charClass != null && charClass.matches(ch, ignoreCase)) {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case STAR -> {
                        if (ch != '/') {
                            next[s] = true;
                            any = true;
                        }
                    }
                    case DOUBLE_STAR -> {
                        next[s] = true;
                        any = true;
                    }
                    default -> {
                    }
                }
            }
            if (!any) {
                return false;
            }
            epsilonClosure(next);
            boolean[] swap = current;
            current = next;
            next = swap;
            java.util.Arrays.fill(next, false);
        }
        return current[stateCount - 1];
    }

    /** Forward-only epsilon closure: every epsilon target index is strictly greater than its source index. */
    private void epsilonClosure(boolean[] active) {
        for (int s = 0; s < kinds.length; s++) {
            if (!active[s]) {
                continue;
            }
            switch (kinds[s]) {
                case STAR, DOUBLE_STAR -> active[s + 1] = true;
                case JUMP -> active[targets[s][0]] = true;
                case SPLIT -> {
                    for (int target : targets[s]) {
                        active[target] = true;
                    }
                }
                default -> {
                }
            }
        }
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

    private static final int[] EMPTY = new int[0];

    private static Builder build(String glob) {
        Builder builder = new Builder();
        int splitIndex = -1;
        List<Integer> altStarts = new ArrayList<>();
        List<Integer> altJumps = new ArrayList<>();
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i++);
            switch (c) {
                case '\\' -> {
                    if (i == glob.length()) {
                        throw new PatternSyntaxException("No character to escape", glob, i - 1);
                    }
                    builder.add(Kind.LITERAL, glob.charAt(i++), null, EMPTY);
                }
                case '[' -> i = appendClass(glob, i, builder);
                case '{' -> {
                    if (splitIndex >= 0) {
                        throw new PatternSyntaxException("Cannot nest groups", glob, i - 1);
                    }
                    altStarts.clear();
                    altJumps.clear();
                    splitIndex = builder.add(Kind.SPLIT, EOL, null, EMPTY);
                    altStarts.add(builder.kinds.size());
                }
                case ',' -> {
                    if (splitIndex >= 0) {
                        altJumps.add(builder.add(Kind.JUMP, EOL, null, new int[] {0}));
                        altStarts.add(builder.kinds.size());
                    } else {
                        builder.add(Kind.LITERAL, ',', null, EMPTY);
                    }
                }
                case '}' -> {
                    if (splitIndex >= 0) {
                        int afterIndex = builder.kinds.size();
                        int[] branchTargets = new int[altStarts.size()];
                        for (int b = 0; b < altStarts.size(); b++) {
                            branchTargets[b] = altStarts.get(b);
                        }
                        builder.targets.set(splitIndex, branchTargets);
                        for (int jumpIndex : altJumps) {
                            builder.targets.get(jumpIndex)[0] = afterIndex;
                        }
                        splitIndex = -1;
                    } else {
                        builder.add(Kind.LITERAL, '}', null, EMPTY);
                    }
                }
                case '*' -> {
                    if (i < glob.length() && glob.charAt(i) == '*') {
                        builder.add(Kind.DOUBLE_STAR, EOL, null, EMPTY);
                        i++;
                    } else {
                        builder.add(Kind.STAR, EOL, null, EMPTY);
                    }
                }
                case '?' -> builder.add(Kind.ANY_NAME_CHAR, EOL, null, EMPTY);
                default -> builder.add(Kind.LITERAL, c, null, EMPTY);
            }
        }
        if (splitIndex >= 0) {
            throw new PatternSyntaxException("Missing '}'", glob, glob.length() - 1);
        }
        builder.add(Kind.MATCH, EOL, null, EMPTY);
        return builder;
    }

    /** Parses the character class starting at {@code start} (just after {@code [}) and returns the index after its {@code ]}. */
    private static int appendClass(String glob, int start, Builder builder) {
        int i = start;
        boolean negated = false;
        List<Character> starts = new ArrayList<>();
        List<Character> ends = new ArrayList<>();
        if (peek(glob, i) == '^') {
            starts.add('^');
            ends.add('^');
            i++;
        } else {
            if (peek(glob, i) == '!') {
                negated = true;
                i++;
            }
            if (peek(glob, i) == '-') {
                starts.add('-');
                ends.add('-');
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
            if (c == '-') {
                if (!hasRangeStart) {
                    throw new PatternSyntaxException("Invalid range", glob, i - 1);
                }
                c = i < glob.length() ? glob.charAt(i++) : EOL;
                if (c == EOL || c == ']') {
                    starts.add('-');
                    ends.add('-');
                    break;
                }
                if (c == '/') {
                    throw new PatternSyntaxException("Explicit 'name separator' in class", glob, i - 1);
                }
                if (c < last) {
                    throw new PatternSyntaxException("Invalid range", glob, i - 3);
                }
                ends.set(ends.size() - 1, c);
                hasRangeStart = false;
            } else {
                starts.add(c);
                ends.add(c);
                hasRangeStart = true;
                last = c;
            }
        }
        if (c != ']') {
            throw new PatternSyntaxException("Missing ']'", glob, i - 1);
        }
        char[] lo = new char[starts.size()];
        char[] hi = new char[ends.size()];
        for (int r = 0; r < lo.length; r++) {
            lo[r] = starts.get(r);
            hi[r] = ends.get(r);
        }
        builder.add(Kind.CHAR_CLASS, EOL, new CharClass(lo, hi, negated), EMPTY);
        return i;
    }

    private static boolean charsEqual(char a, char b, boolean ignoreCase) {
        if (a == b) {
            return true;
        }
        if (!ignoreCase) {
            return false;
        }
        char ua = Character.toUpperCase(a);
        char ub = Character.toUpperCase(b);
        return ua == ub || Character.toLowerCase(ua) == Character.toLowerCase(ub);
    }

    private static boolean inRange(char c, char lo, char hi, boolean ignoreCase) {
        if (c >= lo && c <= hi) {
            return true;
        }
        if (!ignoreCase) {
            return false;
        }
        char u = Character.toUpperCase(c);
        if (u >= lo && u <= hi) {
            return true;
        }
        char l = Character.toLowerCase(u);
        return l >= lo && l <= hi;
    }

    private static char peek(String text, int index) {
        return index < text.length() ? text.charAt(index) : EOL;
    }
}
