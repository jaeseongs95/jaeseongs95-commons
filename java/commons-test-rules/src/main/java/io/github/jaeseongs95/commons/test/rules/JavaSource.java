// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The string literals and text blocks of a Java source, for the static checks of the SQL that it holds. {@link #skeleton} is the
 * source without its comments, in which the n-th string stands as {@code "n"}; strings that are joined by {@code +} or by an
 * {@code append} after the other are one string.
 */
public final class JavaSource {

    /** What joins two parts of a text: a {@code +}, or the next {@code append} of a builder. */
    private static final String AND_THEN = "\\s*(?:\\+|\\)\\s*\\.\\s*append\\s*\\()\\s*";
    private static final Pattern JOINED = Pattern.compile("\"(\\d+)\"" + AND_THEN + "\"(\\d+)\"");
    /** The text before a value: a comparison, the start of an IN list or an open quote. */
    private static final Pattern BEFORE_A_VALUE = Pattern.compile("(?is)(?:[=<>']|\\bLIKE|\\bIN\\s*\\()\\s*$");
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:(\\d+)\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?([a-zA-Z%])");
    private static final Pattern APPENDED = Pattern.compile("\"(\\d+)\"" + AND_THEN);
    private static final Pattern NEXT_STRING = Pattern.compile(AND_THEN + "\"(\\d+)\"");
    private static final Pattern COLUMN_OF_A_TABLE = Pattern.compile("\\.(?:[a-z]|$)");
    private static final Pattern FORMAT = Pattern.compile(
            "(?:\"(?<text>\\d+)\"|\\b(?<constant>[A-Z][A-Z0-9_]*)|(?<other>[\\w)]))\\s*\\.\\s*formatted\\s*\\(|\\bString\\s*\\.\\s*format\\s*\\(");
    /** What the author of a statement wrote: a string, a number or a constant (an enum constant and its name too). */
    private static final String WRITTEN = "\"\\d+\"|-?\\d+L?|(?:[A-Z]\\w*\\.)*[A-Z][A-Z0-9_]*(?:\\.(?:name|token)\\(\\))?";
    private static final Pattern CONSTANT = Pattern.compile("\\bstatic\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"(\\d+)\"\\s*;");

    /** One string of a source that is joined, with the line on which its first part begins. */
    record Literal(long line, String text) {
    }

    private final List<String> strings = new ArrayList<>();
    private final List<Long> lines = new ArrayList<>();
    /** The skeleton before the strings are joined. */
    private final String apart;
    private final String skeleton;

    /**
     * Reads a source.
     *
     * @param source the text of a Java file
     */
    public JavaSource(String source) {
        this(source, true);
    }

    private JavaSource(String source, boolean joined) {
        Matcher lexeme = CodingScan.LEXEME.matcher(source);
        StringBuilder out = new StringBuilder();
        while (lexeme.find()) {
            lexeme.appendReplacement(out,
                    Matcher.quoteReplacement(standIn(lexeme.group(), SourceFiles.lineOf(source, lexeme.start()))));
        }
        lexeme.appendTail(out);
        this.apart = out.toString();
        this.skeleton = joined ? join(apart) : apart;
    }

    /** What stands for a lexeme in the skeleton, followed by the line breaks of the lexeme, so that a place keeps its line. */
    private String standIn(String lexeme, long line) {
        return code(lexeme, line) + "\n".repeat((int) lexeme.chars().filter(c -> c == '\n').count());
    }

    private String code(String lexeme, long line) {
        if (lexeme.startsWith("/")) {
            return " ";
        }
        if (lexeme.startsWith("'")) {
            return "'c'";
        }
        int quotes = lexeme.startsWith("\"\"\"") ? 3 : 1;
        strings.add(lexeme.substring(quotes, lexeme.length() - quotes).replace("\\\n", "").replace("\\\\", "\\")
                .replace("\\\"", "\""));
        lines.add(line);
        return "\"" + (strings.size() - 1) + "\"";
    }

    /** Joins the strings that follow each other into the later one; the earlier one is empty then. */
    private String join(String text) {
        String joined = text;
        Matcher pair = JOINED.matcher(joined);
        while (pair.find()) {
            int first = Integer.parseInt(pair.group(1));
            int second = Integer.parseInt(pair.group(2));
            strings.set(second, strings.get(first) + strings.get(second));
            lines.set(second, lines.get(first));
            strings.set(first, "");
            joined = joined.substring(0, pair.start()) + "\"" + second + "\"" + joined.substring(pair.end());
            pair = JOINED.matcher(joined);
        }
        return joined;
    }

    /**
     * Every string of the source, in the order of the source.
     *
     * @return the strings, those that are joined as one
     */
    public List<String> strings() {
        return strings.stream().filter(text -> !text.isEmpty()).toList();
    }

    /**
     * The strings with their lines, with a {@code static final String} constant of the same source in place of its name where it
     * is joined to another part. The source is read again, so the reading of the other methods does not change.
     */
    static List<Literal> literals(String source) {
        JavaSource read = new JavaSource(source, false);
        String text = read.apart;
        Matcher constant = CONSTANT.matcher(read.apart);
        while (constant.find()) {
            String name = Pattern.quote(constant.group(1));
            Pattern used = Pattern.compile("(?<=\\+|append\\()(\\s*+)" + name + "(?![\\w(.])|(?<![\\w.])" + name + "(?=\\s*\\+)");
            int value = Integer.parseInt(constant.group(2));
            String before = text;
            text = used.matcher(before).replaceAll(use -> {
                read.strings.add(read.strings.get(value));
                read.lines.add(SourceFiles.lineOf(before, use.start()));
                String blanks = use.group(1) == null ? "" : use.group(1);
                return Matcher.quoteReplacement(blanks + "\"" + (read.strings.size() - 1) + "\"");
            });
        }
        List<Literal> literals = new ArrayList<>();
        Matcher string = Pattern.compile("\"(\\d+)\"").matcher(read.join(text));
        while (string.find()) {
            int index = Integer.parseInt(string.group(1));
            literals.add(new Literal(read.lines.get(index), read.strings.get(index)));
        }
        return literals;
    }

    /**
     * The expressions whose value becomes a part of the text of a statement where a bind parameter belongs: after a comparison, in
     * an {@code IN} list or in quotes, joined with {@code +} or {@code append}, or filled in by {@code formatted} or
     * {@code String.format}. What the author wrote is none of them (a string, a constant, the name of an enum constant), except
     * behind an open quote, and neither is the table of a column ({@code "x.id = " + table + ".id"}).
     *
     * @param parameterClasses the simple names of classes whose static methods give only text that the author wrote, such as one
     *                         that names the bind parameters of constants
     * @return the expressions, in the order they are found
     */
    public List<String> pastedValues(String... parameterClasses) {
        Pattern written = Pattern.compile(Stream.concat(Stream.of(WRITTEN), Stream.of(parameterClasses)
                .map(name -> Pattern.quote(name) + "\\.\\w+\\(.*\\)")).collect(Collectors.joining("|")), Pattern.DOTALL);
        List<String> pasted = new ArrayList<>();
        Matcher appended = APPENDED.matcher(skeleton);
        while (appended.find()) {
            String before = strings.get(Integer.parseInt(appended.group(1)));
            String value = expressionAt(appended.end());
            if (BEFORE_A_VALUE.matcher(before).find() && !namesTheTableOfAColumn(appended.end() + value.length())
                    && (before.stripTrailing().endsWith("'") || !written.matcher(value).matches())) {
                pasted.add(value);
            }
        }
        Matcher format = FORMAT.matcher(skeleton);
        while (format.find()) {
            List<String> arguments = argumentsAt(format.end());
            boolean method = format.group("text") == null && format.group("constant") == null && format.group("other") == null;
            String text = method ? textOf(arguments.removeFirst()) : receiver(format);
            pasted.addAll(filledIn(text, arguments, written));
        }
        return pasted;
    }

    /** Whether the string that is joined at {@code end} goes on with a dot and a column. */
    private boolean namesTheTableOfAColumn(int end) {
        Matcher next = NEXT_STRING.matcher(skeleton).region(end, skeleton.length());
        return next.lookingAt() && COLUMN_OF_A_TABLE.matcher(strings.get(Integer.parseInt(next.group(1)))).lookingAt();
    }

    /** The arguments that fill the places of a value in {@code text} and that the author did not write. */
    private static List<String> filledIn(String text, List<String> arguments, Pattern written) {
        List<String> pasted = new ArrayList<>();
        Matcher placeholder = PLACEHOLDER.matcher(text);
        int next = 0;
        while (placeholder.find()) {
            if ("%".equals(placeholder.group(2)) || "n".equals(placeholder.group(2))) {
                continue;
            }
            int index = placeholder.group(1) == null ? next++ : Integer.parseInt(placeholder.group(1)) - 1;
            if (BEFORE_A_VALUE.matcher(text.substring(0, placeholder.start())).find()
                    && !COLUMN_OF_A_TABLE.matcher(text.substring(placeholder.end())).lookingAt()
                    && !written.matcher(arguments.get(index)).matches()) {
                pasted.add(arguments.get(index));
            }
        }
        return pasted;
    }

    /** The text that {@code formatted} is called on: a string, a constant of this source, or an expression in parentheses. */
    private String receiver(Matcher format) {
        if (format.group("text") != null) {
            return strings.get(Integer.parseInt(format.group("text")));
        }
        if (format.group("constant") != null) {
            return textOf(format.group("constant"));
        }
        int end = format.start("other");
        int depth = 0;
        for (int i = end; i >= 0; i--) {
            char c = skeleton.charAt(i);
            depth += c == ')' ? 1 : c == '(' ? -1 : 0;
            if (depth == 0) {
                return textOf(skeleton.substring(i, end + 1));
            }
        }
        throw new IllegalStateException("no text to format before " + skeleton.substring(format.start(), format.end()));
    }

    /** The strings of an expression, one after the other; a constant stands for the expression that this source gives it. */
    private String textOf(String expression) {
        Matcher declaration = Pattern.compile("\\b" + Pattern.quote(expression) + "\\s*=(?!=)").matcher(skeleton);
        String written = expression.matches("\\w+") && declaration.find() ? expressionsUpToTheEnd(declaration.end()) : expression;
        return Pattern.compile("\"(\\d+)\"").matcher(written).results()
                .map(string -> strings.get(Integer.parseInt(string.group(1)))).collect(Collectors.joining());
    }

    private String expressionsUpToTheEnd(int start) {
        return skeleton.substring(start, skeleton.indexOf(';', start));
    }

    /** The operand that starts at {@code start}: up to the next operator, comma or closing parenthesis outside its own parentheses. */
    private String expressionAt(int start) {
        return upTo("+,;?:", start);
    }

    private List<String> argumentsAt(int start) {
        List<String> arguments = new ArrayList<>();
        int from = start;
        while (true) {
            String argument = upTo(",", from);
            arguments.add(argument);
            int end = skeleton.indexOf(argument, from) + argument.length();
            while (Character.isWhitespace(skeleton.charAt(end))) {
                end++;
            }
            if (skeleton.charAt(end) != ',') {
                return arguments;
            }
            from = end + 1;
        }
    }

    private String upTo(String stops, int start) {
        int depth = 0;
        for (int i = start; i < skeleton.length(); i++) {
            char c = skeleton.charAt(i);
            if (depth == 0 && (c == ')' || stops.indexOf(c) >= 0)) {
                return skeleton.substring(start, i).strip();
            }
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
        }
        return skeleton.substring(start).strip();
    }
}
