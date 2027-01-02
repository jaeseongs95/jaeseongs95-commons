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
     * The codes of one enum and the text of each.
     *
     * @param <E>       the enum of the codes
     * @param codeEnum  the enum whose constants name the texts; the sources write it with its simple name
     * @param templates the text of a constant, or null for one whose arguments are not counted
     */
    public record Codes<E extends Enum<E>>(Class<E> codeEnum, Function<E, @Nullable String> templates) {

        private @Nullable Constant constant(String name) {
            for (E constant : codeEnum.getEnumConstants()) {
                if (constant.name().equals(name)) {
                    return new Constant(name, templates.apply(constant));
                }
            }
            return null;
        }
    }

    /**
     * What a check found.
     *
     * @param places how many places were counted: those that pass a constant that has a text, with arguments that are written there
     * @param tooFew one text per place that gives fewer arguments than its text shows, as
     *               {@code file:line CONSTANT shows n argument(s) and gets m}
     */
    public record Result(int places, List<String> tooFew) {

        /** Keeps a copy of the places. */
        public Result {
            tooFew = List.copyOf(tooFew);
        }
    }

    /** One constant of a code enum with its text. */
    private record Constant(String name, @Nullable String template) {
    }

    /**
     * Counts the places under the roots that make a failure, and reports those that give a text fewer arguments than it shows. The
     * sources are parsed once for all the enums. Two forms are counted: a construction that passes a constant of one of the enums
     * followed by a {@code List.of(..)}, whose elements are the arguments; and a call of a static method of {@code thrownType}
     * (written with the class, or imported) that passes the constant followed by the arguments one by one, of which the parameter
     * of a {@code catch} around the call (a cause) and a list written there (allowed values) are not arguments.
     *
     * @param roots      folders or single files of the sources
     * @param thrownType the type whose static methods make failures
     * @param codes      the enums of the codes with their texts, at least one
     * @return the number of places and those with too few arguments
     * @throws IllegalArgumentException when no enum is given, the roots hold no Java file or a file cannot be parsed
     */
    public static Result check(List<Path> roots, Class<? extends Throwable> thrownType, Codes<?>... codes) {
        if (codes.length == 0) {
            throw new IllegalArgumentException("no code to check");
        }
        Set<String> factories = Arrays.stream(thrownType.getMethods()).filter(method -> Modifier.isStatic(method.getModifiers()))
                .map(Method::getName).collect(Collectors.toSet());
        Counter.Found found = new Counter.Found();
        for (JavaTrees.Source source : JavaTrees.parse(SourceFiles.required(SourceFiles.under(roots, ".java"), roots))) {
            new Counter(source, thrownType.getSimpleName(), factories, List.of(codes), found).scan(source.tree(), null);
        }
        return new Result(found.places, found.tooFew);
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
    private static final class Counter extends TreeScanner<@Nullable Void, @Nullable Void> {

        /** What the files that were walked have given so far. */
        private static final class Found {
            private int places;
            private final List<String> tooFew = new ArrayList<>();
        }

        private final JavaTrees.Source source;
        private final String thrown;
        private final Set<String> factories;
        private final List<Codes<?>> codes;
        private final Found found;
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
                Constant constant = constantOf(arguments.get(at));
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
                    Constant constant = constantOf(arguments.get(at));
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

        private @Nullable Constant constantOf(ExpressionTree argument) {
            if (!(argument instanceof MemberSelectTree member)) {
                return null;
            }
            String type = lastName(member.getExpression());
            String name = member.getIdentifier().toString();
            for (Codes<?> code : codes) {
                if (code.codeEnum().getSimpleName().equals(type)) {
                    return code.constant(name);
                }
            }
            return null;
        }

        private void count(Tree place, Constant constant, int given) {
            String template = constant.template();
            if (template == null) {
                return;
            }
            found.places++;
            if (given < shown(template)) {
                found.tooFew.add(source.file().toString().replace('\\', '/') + ":" + source.line(place) + " " + constant.name()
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
