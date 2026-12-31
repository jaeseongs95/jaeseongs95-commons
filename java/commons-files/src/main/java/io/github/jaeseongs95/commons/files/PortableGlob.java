// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private static final int EOL = -1;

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

    private record CharClass(int[] starts, int[] ends, boolean negated) {
        boolean matches(int codePoint, boolean ignoreCase) {
            boolean found = false;
            for (int i = 0; i < starts.length; i++) {
                if (inRange(codePoint, starts[i], ends[i], ignoreCase)) {
                    found = true;
                    break;
                }
            }
            return negated != found;
        }
    }

    private static final class Builder {
        final List<Kind> kinds = new ArrayList<>();
        final List<Integer> codePoints = new ArrayList<>();
        final List<@Nullable CharClass> classes = new ArrayList<>();
        final List<int[]> targets = new ArrayList<>();

        int add(Kind kind, int codePoint, @Nullable CharClass charClass, int[] stateTargets) {
            int index = kinds.size();
            kinds.add(kind);
            codePoints.add(codePoint);
            classes.add(charClass);
            targets.add(stateTargets);
            return index;
        }
    }

    private final String glob;
    private final boolean ignoreCase;
    private final Kind[] kinds;
    private final int[] codePoints;
    private final @Nullable CharClass[] classes;
    private final int[][] targets;

    private PortableGlob(String glob, boolean ignoreCase, Builder builder) {
        this.glob = glob;
        this.ignoreCase = ignoreCase;
        int size = builder.kinds.size();
        this.kinds = builder.kinds.toArray(Kind[]::new);
        this.codePoints = new int[size];
        this.classes = builder.classes.toArray(CharClass[]::new);
        this.targets = builder.targets.toArray(int[][]::new);
        for (int i = 0; i < size; i++) {
            this.codePoints[i] = builder.codePoints.get(i);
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
     * @throws PatternSyntaxException when the glob is malformed (an escape with nothing after it, an unclosed class or group, an empty class, a nested group, a {@code /} or a bad range in a class)
     */
    public static PortableGlob compile(String glob, boolean ignoreCase) {
        Objects.requireNonNull(glob, "glob");
        return new PortableGlob(glob, ignoreCase, build(glob));
    }

    private static final int SEG_EMPTY = 1;
    private static final int SEG_ONE_DOT = 2;
    private static final int SEG_TWO_DOTS = 4;
    private static final int SEG_VALID = 8;
    private static final int SEG_BAD_END = SEG_EMPTY | SEG_ONE_DOT | SEG_TWO_DOTS;

    /**
     * Compiles a case-sensitive glob matching everything below the folders matched by {@code folder}.
     *
     * @param folder the non-empty relative folder glob prefix (no leading, trailing, or doubled {@code /}, no empty group alternatives, and no {@code .} or {@code ..} segments, whether escaped, inside groups, or written as dot-only character classes)
     * @return the compiled {@code PortableGlob} for {@code folder + "/**"}
     * @throws NullPointerException when {@code folder} is {@code null}
     * @throws IllegalArgumentException when {@code folder} is empty, starts or ends with {@code /}, contains {@code //}, contains an empty alternative, or can match {@code .} or {@code ..} segments
     * @throws PatternSyntaxException when {@code folder} is malformed (for example a trailing unescaped backslash)
     */
    public static PortableGlob below(String folder) {
        Objects.requireNonNull(folder, "folder");
        if (folder.isEmpty()) {
            throw new IllegalArgumentException("folder must be a non-empty relative prefix");
        }
        // Validate glob syntax first so trailing unescaped '\' fails loudly instead of escaping the appended '/'.
        PortableGlob prefix = compile(folder);
        rejectEmptyGroupAlternatives(folder);
        prefix.validateBelowNfa();
        return compile(folder + "/**");
    }

    /** Rejects empty {@code {...}} group alternatives in a single linear pass over the validated glob text. */
    private static void rejectEmptyGroupAlternatives(String folder) {
        boolean inClass = false;
        boolean inGroup = false;
        boolean altHasToken = false;
        int i = 0;
        while (i < folder.length()) {
            int c = folder.codePointAt(i);
            i += Character.charCount(c);
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                }
                continue;
            }
            if (c == '\\' && i < folder.length()) {
                int escaped = folder.codePointAt(i);
                i += Character.charCount(escaped);
                if (inGroup) {
                    altHasToken = true;
                }
                continue;
            }
            if (c == '[') {
                inClass = true;
                if (inGroup) {
                    altHasToken = true;
                }
                if (peek(folder, i) == '^') {
                    i++;
                } else {
                    if (peek(folder, i) == '!') {
                        i++;
                    }
                    if (peek(folder, i) == '-') {
                        i++;
                    }
                }
                continue;
            }
            if (c == '{') {
                inGroup = true;
                altHasToken = false;
                continue;
            }
            if (c == ',' && inGroup) {
                if (!altHasToken) {
                    throw new IllegalArgumentException("folder must not contain empty group alternatives");
                }
                altHasToken = false;
                continue;
            }
            if (c == '}' && inGroup) {
                if (!altHasToken) {
                    throw new IllegalArgumentException("folder must not contain empty group alternatives");
                }
                inGroup = false;
                continue;
            }
            if (inGroup) {
                altHasToken = true;
            }
        }
    }

    /**
     * Validates in {@code O(M)} time and space over the forward DAG NFA that no matched path can have an empty,
     * leading/trailing {@code /}, {@code //}, {@code .}, or {@code ..} segment.
     */
    private void validateBelowNfa() {
        int[] mask = new int[kinds.length];
        mask[0] = SEG_EMPTY;
        for (int s = 0; s < kinds.length; s++) {
            int m = mask[s];
            if (m == 0) {
                continue;
            }
            switch (kinds[s]) {
                case SPLIT -> {
                    for (int target : targets[s]) {
                        mask[target] |= m;
                    }
                }
                case JUMP -> mask[targets[s][0]] |= m;
                case MATCH -> {
                    if ((m & SEG_BAD_END) != 0) {
                        throw new IllegalArgumentException("folder must not contain empty, leading/trailing '/', '.', or '..' segments");
                    }
                }
                case LITERAL -> {
                    int cp = codePoints[s];
                    if (cp == '/') {
                        if ((m & SEG_BAD_END) != 0) {
                            throw new IllegalArgumentException("folder must not contain empty, leading/trailing '/', '.', or '..' segments");
                        }
                        mask[s + 1] |= SEG_EMPTY;
                    } else if (cp == '.') {
                        mask[s + 1] |= advanceDot(m);
                    } else {
                        mask[s + 1] |= SEG_VALID;
                    }
                }
                case CHAR_CLASS -> {
                    CharClass charClass = classes[s];
                    if (charClass != null && isSingletonDot(charClass)) {
                        mask[s + 1] |= advanceDot(m);
                    } else {
                        mask[s + 1] |= SEG_VALID;
                    }
                }
                case ANY_NAME_CHAR, STAR, DOUBLE_STAR -> mask[s + 1] |= SEG_VALID;
            }
        }
    }

    private static int advanceDot(int mask) {
        int next = 0;
        if ((mask & SEG_EMPTY) != 0) {
            next |= SEG_ONE_DOT;
        }
        if ((mask & SEG_ONE_DOT) != 0) {
            next |= SEG_TWO_DOTS;
        }
        if ((mask & (SEG_TWO_DOTS | SEG_VALID)) != 0) {
            next |= SEG_VALID;
        }
        return next;
    }

    private static boolean isSingletonDot(CharClass charClass) {
        if (charClass.negated() || charClass.starts().length == 0) {
            return false;
        }
        for (int i = 0; i < charClass.starts().length; i++) {
            if (charClass.starts()[i] != '.' || charClass.ends()[i] != '.') {
                return false;
            }
        }
        return true;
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
        for (int pos = 0; pos < portablePath.length(); ) {
            int cp = portablePath.codePointAt(pos);
            pos += Character.charCount(cp);
            boolean any = false;
            for (int s = 0; s < stateCount; s++) {
                if (!current[s]) {
                    continue;
                }
                switch (kinds[s]) {
                    case LITERAL -> {
                        if (codePointsEqual(cp, codePoints[s], ignoreCase)) {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case ANY_NAME_CHAR -> {
                        if (cp != '/') {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case CHAR_CLASS -> {
                        CharClass charClass = classes[s];
                        if (cp != '/' && charClass != null && charClass.matches(cp, ignoreCase)) {
                            next[s + 1] = true;
                            any = true;
                        }
                    }
                    case STAR -> {
                        if (cp != '/') {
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
            int c = glob.codePointAt(i);
            i += Character.charCount(c);
            switch (c) {
                case '\\' -> {
                    if (i == glob.length()) {
                        throw new PatternSyntaxException("No character to escape", glob, i - 1);
                    }
                    int escaped = glob.codePointAt(i);
                    i += Character.charCount(escaped);
                    builder.add(Kind.LITERAL, escaped, null, EMPTY);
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
                    if (i < glob.length() && glob.codePointAt(i) == '*') {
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
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        if (peek(glob, i) == '^') {
            starts.add((int) '^');
            ends.add((int) '^');
            i++;
        } else {
            if (peek(glob, i) == '!') {
                negated = true;
                i++;
            }
            if (peek(glob, i) == '-') {
                starts.add((int) '-');
                ends.add((int) '-');
                i++;
            }
        }
        boolean hasRangeStart = false;
        int last = 0;
        int c = EOL;
        while (i < glob.length()) {
            c = glob.codePointAt(i);
            int width = Character.charCount(c);
            i += width;
            if (c == ']') {
                break;
            }
            if (c == '/') {
                throw new PatternSyntaxException("Explicit 'name separator' in class", glob, i - width);
            }
            if (c == '-') {
                if (!hasRangeStart) {
                    throw new PatternSyntaxException("Invalid range", glob, i - width);
                }
                if (i >= glob.length()) {
                    c = EOL;
                    break;
                }
                int endPoint = glob.codePointAt(i);
                int endWidth = Character.charCount(endPoint);
                i += endWidth;
                if (endPoint == ']') {
                    starts.add((int) '-');
                    ends.add((int) '-');
                    c = ']';
                    break;
                }
                if (endPoint == '/') {
                    throw new PatternSyntaxException("Explicit 'name separator' in class", glob, i - endWidth);
                }
                if (endPoint < last) {
                    throw new PatternSyntaxException("Invalid range", glob, i - endWidth - 1);
                }
                ends.set(ends.size() - 1, endPoint);
                c = endPoint;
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
        if (starts.isEmpty()) {
            throw new PatternSyntaxException("Empty character class", glob, i - 1);
        }
        int[] lo = new int[starts.size()];
        int[] hi = new int[ends.size()];
        for (int r = 0; r < lo.length; r++) {
            lo[r] = starts.get(r);
            hi[r] = ends.get(r);
        }
        builder.add(Kind.CHAR_CLASS, EOL, new CharClass(lo, hi, negated), EMPTY);
        return i;
    }

    private static boolean codePointsEqual(int a, int b, boolean ignoreCase) {
        if (a == b) {
            return true;
        }
        if (!ignoreCase) {
            return false;
        }
        int[] equivalents = CaseFolding.equivalents(a);
        if (equivalents == null) {
            return false;
        }
        for (int eq : equivalents) {
            if (eq == b) {
                return true;
            }
        }
        return false;
    }

    private static boolean inRange(int cp, int lo, int hi, boolean ignoreCase) {
        if (cp >= lo && cp <= hi) {
            return true;
        }
        if (!ignoreCase) {
            return false;
        }
        int[] equivalents = CaseFolding.equivalents(cp);
        if (equivalents == null) {
            return false;
        }
        for (int eq : equivalents) {
            if (eq >= lo && eq <= hi) {
                return true;
            }
        }
        return false;
    }

    /** Lazy Union-Find equivalence table over all Unicode simple case-folding relationships. */
    private static final class CaseFolding {
        private static final Map<Integer, int[]> EQUIVALENTS = buildEquivalents();

        private CaseFolding() {
        }

        static int @Nullable [] equivalents(int codePoint) {
            return EQUIVALENTS.get(codePoint);
        }

        private static Map<Integer, int[]> buildEquivalents() {
            Map<Integer, Integer> parent = new HashMap<>();
            for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
                int upper = Character.toUpperCase(cp);
                int lower = Character.toLowerCase(cp);
                int title = Character.toTitleCase(cp);
                if (upper != cp) {
                    union(parent, cp, upper);
                }
                if (lower != cp) {
                    union(parent, cp, lower);
                }
                if (title != cp) {
                    union(parent, cp, title);
                }
            }
            Map<Integer, List<Integer>> groups = new HashMap<>();
            for (int cp : parent.keySet()) {
                groups.computeIfAbsent(find(parent, cp), _ -> new ArrayList<>()).add(cp);
            }
            Map<Integer, int[]> table = HashMap.newHashMap(parent.size());
            for (List<Integer> group : groups.values()) {
                int[] members = new int[group.size()];
                for (int i = 0; i < group.size(); i++) {
                    members[i] = group.get(i);
                }
                for (int member : members) {
                    table.put(member, members);
                }
            }
            return table;
        }

        private static int find(Map<Integer, Integer> parent, int x) {
            int root = x;
            while (true) {
                Integer next = parent.get(root);
                if (next == null || next == root) {
                    break;
                }
                root = next;
            }
            int current = x;
            while (current != root) {
                int next = parent.get(current);
                parent.put(current, root);
                current = next;
            }
            return root;
        }

        private static void union(Map<Integer, Integer> parent, int a, int b) {
            parent.putIfAbsent(a, a);
            parent.putIfAbsent(b, b);
            int rootA = find(parent, a);
            int rootB = find(parent, b);
            if (rootA != rootB) {
                parent.put(rootB, rootA);
            }
        }
    }

    private static int peek(String text, int index) {
        return index < text.length() ? text.codePointAt(index) : EOL;
    }
}
