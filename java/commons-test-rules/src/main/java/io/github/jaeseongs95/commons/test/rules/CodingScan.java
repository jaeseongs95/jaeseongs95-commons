// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import io.github.jaeseongs95.commons.test.rules.CaughtFailures.Caught;

/**
 * Source scan for the rules about catch blocks and string comparisons. Both read the tree of the parser, in which the text of a
 * literal and a comment are no code. A build names its own boundary files.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CodingScan {

    /** Text block, string, char, block comment or line comment, in the order a Java lexer meets them. */
    public static final Pattern LEXEME = Pattern.compile(
            "\"\"\"(?s:[^\"\\\\]++|\\\\.|\"(?!\"\"))*+\"\"\""
                    + "|\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|'(?:[^'\\\\\\n]++|\\\\.)*+'|/\\*(?s:.*?)\\*/|//[^\\n]*");
    private static final Set<String> BROAD = Set.of("Exception", "Throwable", "RuntimeException", "Error");
    private static final Set<String> TEXT_COMPARISONS = Set.of("equals", "equalsIgnoreCase");

    /**
     * No empty catch, no catch of SQLException (outside a directory named {@code sqlAllowedDirectory}, the driver boundary) and
     * no catch of Exception, Throwable, RuntimeException or Error outside the named boundary files. A block that throws what it
     * caught again on every way through it, or keeps it in the failure that the method throws, hides nothing: it may catch any of
     * these.
     *
     * @param broadAllowedFiles   the files that may catch a broad type, each by its path below the deepest folder that holds every root,
     *                            with {@code /} on every system (the file name when the root is its folder)
     * @param sqlAllowedDirectory the folder name in whose files SQLException may be caught, or null for none
     * @param sqlAdvice           what a finding of SQLException tells the reader to do instead, empty for nothing
     * @param roots               the folders of the sources
     * @return one text per finding, which begins with the file and the line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> catchProblems(Set<String> broadAllowedFiles, @Nullable String sqlAllowedDirectory, String sqlAdvice,
            Path... roots) {
        return scanCatches(broadAllowedFiles, (file, _) -> inDirectory(file, sqlAllowedDirectory),
                sqlAdvice.isBlank() ? "" : " (" + sqlAdvice + ")", roots);
    }

    /**
     * The same rule for the code of tests, which prepares and reads a test database over JDBC itself: SQLException may be caught
     * anywhere to say in another failure what the statement was for, for with the caught one as its cause nothing is hidden.
     *
     * @param broadAllowedFiles the files that may catch a broad type, by their paths as {@link #catchProblems} takes them
     * @param roots             the folders of the sources
     * @return one text per finding, which begins with the file and the line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> catchProblemsOfTests(Set<String> broadAllowedFiles, Path... roots) {
        return scanCatches(broadAllowedFiles, (_, caught) -> caught.told(), " and does not throw a failure with it on every way",
                roots);
    }

    private static List<String> scanCatches(Set<String> broadAllowedFiles, BiPredicate<Path, Caught> sqlAllowed, String sqlAdvice,
            Path... roots) {
        List<String> problems = new ArrayList<>();
        List<Path> files = SourceFiles.requiredJavaUnder(roots);
        Path base = SourceFiles.commonFolder(roots);
        for (JavaTrees.Source source : JavaTrees.parse(files)) {
            Path file = source.file();
            boolean broadAllowed = broadAllowedFiles.contains(SourceFiles.key(base, file));
            for (Caught caught : CaughtFailures.in(source)) {
                String place = file + ":" + caught.line();
                if (caught.empty()) {
                    problems.add(place + ": empty catch block");
                }
                if (caught.passedOn()) {
                    continue;
                }
                for (String type : caught.types()) {
                    if (BROAD.contains(type) && !broadAllowed) {
                        problems.add(place + ": catches " + type);
                    }
                    if ("SQLException".equals(type) && !sqlAllowed.test(file, caught)) {
                        problems.add(place + ": catches SQLException" + sqlAdvice);
                    }
                }
            }
        }
        return problems;
    }

    /**
     * No {@code variable.equals("literal")}, which fails on null, and no {@code ==} against a string literal, which compares the
     * objects and not the text.
     *
     * @param roots the folders of the sources
     * @return one text per finding, which begins with the file and the line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> stringProblems(Path... roots) {
        List<String> problems = new ArrayList<>();
        for (JavaTrees.Source source : JavaTrees.parse(SourceFiles.requiredJavaUnder(roots))) {
            new TreeScanner<@Nullable Void, @Nullable Void>() {
                @Override
                public @Nullable Void visitMethodInvocation(MethodInvocationTree call, @Nullable Void unused) {
                    if (call.getMethodSelect() instanceof MemberSelectTree method && call.getArguments().size() == 1
                            && TEXT_COMPARISONS.contains(method.getIdentifier().toString())
                            && isText(call.getArguments().getFirst()) && !isText(method.getExpression())) {
                        report(call, "variable.equals(literal): write \"literal\".equals(variable)");
                    }
                    return super.visitMethodInvocation(call, unused);
                }

                @Override
                public @Nullable Void visitBinary(BinaryTree compared, @Nullable Void unused) {
                    if ((compared.getKind() == Tree.Kind.EQUAL_TO || compared.getKind() == Tree.Kind.NOT_EQUAL_TO)
                            && (isText(compared.getLeftOperand()) || isText(compared.getRightOperand()))) {
                        report(compared, "string compared with == or !=");
                    }
                    return super.visitBinary(compared, unused);
                }

                private void report(Tree place, String what) {
                    problems.add(source.file() + ":" + source.line(place) + ": " + what);
                }
            }.scan(source.tree(), null);
        }
        return problems;
    }

    /** Whether the expression is a string literal, or a sum with one in it. */
    private static boolean isText(ExpressionTree expression) {
        return switch (expression) {
            case LiteralTree literal -> literal.getValue() instanceof String;
            case ParenthesizedTree inner -> isText(inner.getExpression());
            case BinaryTree sum when sum.getKind() == Tree.Kind.PLUS ->
                    isText(sum.getLeftOperand()) || isText(sum.getRightOperand());
            default -> false;
        };
    }

    private static boolean inDirectory(Path file, @Nullable String directory) {
        return directory != null && file.getParent() != null && file.getParent().endsWith(directory);
    }

    /**
     * The text of a source with its comments dropped and the content of every string and character literal blanked.
     *
     * @param file the Java source
     * @return the remaining text
     */
    public static String strip(Path file) {
        return blank(SourceFiles.read(file), false);
    }

    /** As {@link #strip}, but with {@code keepLines} every line of the source stays a line of the answer. */
    static String blank(String source, boolean keepLines) {
        Matcher matcher = LEXEME.matcher(source);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String lexeme = matcher.group();
            boolean comment = lexeme.startsWith("/*") || lexeme.startsWith("//");
            String standIn = comment ? " " : lexeme.startsWith("'") ? "'c'" : "\"\"";
            if (keepLines) {
                standIn += "\n".repeat((int) lexeme.chars().filter(c -> c == '\n').count());
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(standIn));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
