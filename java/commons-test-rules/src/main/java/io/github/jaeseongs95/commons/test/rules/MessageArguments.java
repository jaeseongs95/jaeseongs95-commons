// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * Every place that makes a failure gives its text at least the arguments that the text shows: a placeholder without an argument
 * reaches the reader as it is. An argument that no text shows is allowed. The sources are parsed and not compiled, so the check
 * reads what is written; a place that passes a list made elsewhere is not counted.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessageArguments {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)");
    private static final Set<String> LIST_FACTORIES = Set.of("of", "toList", "copyOf");

    /**
     * The places under the roots that give a text fewer arguments than it shows. Two forms are counted: a construction that
     * passes a constant of the enum followed by a {@code List.of(..)}, whose elements are the arguments; and a call of a static
     * method of {@code thrownType} (written with the class, or imported) that passes the constant followed by the arguments one
     * by one, of which the parameter of a {@code catch} around the call (a cause) and a list written there (allowed values) are
     * not arguments.
     *
     * @param <E>        the enum of the codes
     * @param roots      folders or single files of the sources
     * @param thrownType the type whose static methods make failures
     * @param codeEnum   the enum whose constants name the texts
     * @param templates  the text of a constant, or null for one whose arguments are not counted
     * @return one text per place, as {@code file:line CONSTANT shows n argument(s) and gets m}
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static <E extends Enum<E>> List<String> problems(List<Path> roots, Class<? extends Throwable> thrownType,
            Class<E> codeEnum, Function<E, @Nullable String> templates) {
        Set<String> factories = Arrays.stream(thrownType.getMethods()).filter(method -> Modifier.isStatic(method.getModifiers()))
                .map(Method::getName).collect(Collectors.toSet());
        List<String> problems = new ArrayList<>();
        for (JavaTrees.Source source : JavaTrees.parse(SourceFiles.required(SourceFiles.under(roots, ".java"), roots))) {
            new Counter<>(source, thrownType.getSimpleName(), factories, codeEnum, templates, problems).scan(source.tree(), null);
        }
        return problems;
    }

    /** How many arguments a text shows: one more than its highest placeholder. */
    private static int shown(String text) {
        int count = 0;
        Matcher placeholder = PLACEHOLDER.matcher(text);
        while (placeholder.find()) {
            count = Math.max(count, Integer.parseInt(placeholder.group(1)) + 1);
        }
        return count;
    }

    private static String lastName(Tree name) {
        String text = name.toString();
        return text.substring(text.lastIndexOf('.') + 1);
    }

    /** Walks the tree of one file. */
    @RequiredArgsConstructor
    private static final class Counter<E extends Enum<E>> extends TreeScanner<@Nullable Void, @Nullable Void> {

        private final JavaTrees.Source source;
        private final String thrown;
        private final Set<String> factories;
        private final Class<E> codeEnum;
        private final Function<E, @Nullable String> templates;
        private final List<String> problems;
        /** The names of the parameters of the catches around the place that is visited. */
        private final Deque<String> caught = new ArrayDeque<>();

        @Override
        public @Nullable Void visitCatch(CatchTree node, @Nullable Void unused) {
            caught.push(node.getParameter().getName().toString());
            super.visitCatch(node, unused);
            caught.pop();
            return null;
        }

        @Override
        public @Nullable Void visitNewClass(NewClassTree made, @Nullable Void unused) {
            List<? extends ExpressionTree> arguments = made.getArguments();
            for (int at = 0; at + 1 < arguments.size(); at++) {
                E constant = constantOf(arguments.get(at));
                if (constant != null && arguments.get(at + 1) instanceof MethodInvocationTree list
                        && list.getMethodSelect().toString().endsWith("List.of")) {
                    count(made, constant, list.getArguments().size());
                }
            }
            return super.visitNewClass(made, unused);
        }

        @Override
        public @Nullable Void visitMethodInvocation(MethodInvocationTree call, @Nullable Void unused) {
            if (isFactory(call.getMethodSelect())) {
                List<? extends ExpressionTree> arguments = call.getArguments();
                for (int at = 0; at < arguments.size(); at++) {
                    E constant = constantOf(arguments.get(at));
                    if (constant != null) {
                        boolean noText = at + 1 < arguments.size()
                                && (isCaught(arguments.get(at + 1)) || isList(arguments.get(at + 1)));
                        count(call, constant, arguments.size() - at - (noText ? 2 : 1));
                        break;
                    }
                }
            }
            return super.visitMethodInvocation(call, unused);
        }

        private boolean isFactory(ExpressionTree called) {
            return switch (called) {
                case MemberSelectTree member -> factories.contains(member.getIdentifier().toString())
                        && thrown.equals(lastName(member.getExpression()));
                case IdentifierTree name -> factories.contains(name.getName().toString());
                default -> false;
            };
        }

        private @Nullable E constantOf(ExpressionTree argument) {
            if (!(argument instanceof MemberSelectTree member) || !codeEnum.getSimpleName().equals(lastName(member.getExpression()))) {
                return null;
            }
            String name = member.getIdentifier().toString();
            return Arrays.stream(codeEnum.getEnumConstants()).filter(constant -> constant.name().equals(name)).findFirst()
                    .orElse(null);
        }

        private void count(Tree place, E constant, int given) {
            String template = templates.apply(constant);
            if (template != null && given < shown(template)) {
                problems.add(source.file().toString().replace('\\', '/') + ":" + source.line(place) + " " + constant.name()
                        + " shows " + shown(template) + " argument(s) and gets " + given);
            }
        }

        private boolean isCaught(ExpressionTree argument) {
            return argument instanceof IdentifierTree name && caught.contains(name.getName().toString());
        }

        private static boolean isList(ExpressionTree argument) {
            return argument instanceof MethodInvocationTree call && LIST_FACTORIES.contains(lastName(call.getMethodSelect()));
        }
    }
}
