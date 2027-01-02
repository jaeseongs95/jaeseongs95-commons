// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaEnumConstant;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import java.io.File;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Rules of the way production code is written: what is done with an {@code Optional}, a transaction, a comparison and a wait.
 * A rule answers its {@link Finding}s; a test names its allow list (key and reason) and asks {@link #problems}: a finding that
 * is not allowed, an allowed key that has no reason and an allowed key that no finding uses (a list that outlives the code it
 * excused) are all problems.
 *
 * <p>The bytecode rules see what ArchUnit sees: a call that is in the class files. A call through an interface, or a lambda is
 * not followed (the calls of a lambda body are attributed to the method that holds it). {@link #variableEquals} reads the
 * sources without their comments and the content of their string literals. A rule that has no class or file to read fails.
 *
 * <p>A source rule keys a finding by the path of its file, with {@code /} between the names, from the deepest folder that holds
 * all roots of the call (with one folder as the root, the path below it; with one file, its name), so that one entry of an allow
 * list never covers two files of one name. Roots without such a folder, on two drives, key by the whole path.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PrincipleRules {

    private static final Set<String> TRANSACTIONAL = Set.of("org.springframework.transaction.annotation.Transactional",
            "jakarta.transaction.Transactional");
    private static final String TRANSACTION_TEMPLATE = "org.springframework.transaction.support.TransactionTemplate";
    private static final Set<String> TEMPLATE_RUNS = Set.of("execute", "executeWithoutResult");
    private static final Set<String> FILE_WRITES = Set.of("write", "writeString", "newOutputStream", "newBufferedWriter",
            "copy", "move", "delete", "deleteIfExists", "createFile", "createDirectory", "createDirectories",
            "createTempFile", "createTempDirectory", "createLink", "createSymbolicLink", "setAttribute",
            "setPosixFilePermissions", "setLastModifiedTime", "setOwner", "newByteChannel");
    private static final Set<String> FILE_WRITING_CONSTRUCTORS = Set.of("java.io.FileOutputStream", "java.io.FileWriter",
            "java.io.RandomAccessFile");
    /** {@code equals} only: {@code equalsIgnoreCase} has no null-safe static form, so two variables are compared with it. */
    private static final Pattern EQUALS_CALL = Pattern.compile("\\.\\s*equals\\s*\\(");
    private static final Pattern CONSTANT_NAME = Pattern.compile("[A-Z][A-Z0-9_]*");

    /**
     * One thing a rule found.
     *
     * @param key     what an allow list names it by: {@code Class.member} for the bytecode rules (the class without its package),
     *                the path of the file for the source rules (see the class)
     * @param message what was found, for the text of the failure
     */
    public record Finding(String key, String message) {
    }

    /**
     * A rule of one build, ready for a parameterized test.
     *
     * @param id       the name of the rule in its problems
     * @param findings looks for what breaks it
     * @param allowed  the allow list: key to reason
     */
    public record Rule(String id, Supplier<List<Finding>> findings, Map<String, String> allowed) {

        @Override
        public String toString() {
            return id;
        }

        /**
         * The problems of the code with this rule.
         *
         * @return empty when the rule holds
         */
        public List<String> problems() {
            return PrincipleRules.problems(id, findings.get(), allowed);
        }
    }

    /**
     * Retry and polling are left to something that names its attempts, its waits and what ends it. Refused is a sleep that repeats
     * or can be repeated: inside a loop, in a method that a loop of the same file calls, or handed on as a function (a method
     * reference or a lambda). One sleep in straight code is a delay and no polling. Not found: a wait that repeats by recursion,
     * or through a sleeping method of another file.
     *
     * @param roots folders or single files
     * @return the findings, keyed by the path of the file
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<Finding> handMadeWaits(Path... roots) {
        List<Finding> found = new ArrayList<>();
        List<Path> files = SourceFiles.requiredJavaUnder(roots);
        Path base = SourceFiles.commonFolder(roots);
        for (JavaTrees.Source source : JavaTrees.parse(files)) {
            new Waiting(source, SourceFiles.key(base, source.file()), found).check();
        }
        return found;
    }

    /**
     * The problems of one rule: the findings that the allow list does not name, an allowed key whose reason is blank, and an
     * allowed key that no finding has.
     *
     * @param ruleId   the name of the rule in the problems
     * @param findings what the rule found
     * @param allowed  the allow list: key to reason
     * @return empty when the rule holds
     */
    public static List<String> problems(String ruleId, List<Finding> findings, Map<String, String> allowed) {
        List<String> problems = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Finding finding : findings) {
            if (allowed.containsKey(finding.key())) {
                used.add(finding.key());
            } else {
                problems.add(ruleId + " " + finding.key() + ": " + finding.message());
            }
        }
        new TreeMap<>(allowed).forEach((key, reason) -> {
            if (reason.isBlank()) {
                problems.add(ruleId + " " + key + ": the allow list gives no reason");
            }
            if (!used.contains(key)) {
                problems.add(ruleId + " " + key + ": allowed, but nothing of the code needs it any more (remove the entry)");
            }
        });
        return problems;
    }

    // ---------------------------------------------------------------- bytecode rules

    /**
     * A field, a constructor parameter or a method parameter of the raw type {@code Optional}: an Optional is the answer of a
     * method.
     *
     * @param classes the production classes, at least one
     * @return the findings, keyed by {@code Class.member}
     */
    public static List<Finding> optionalStoredOrPassed(JavaClasses classes) {
        List<Finding> found = new ArrayList<>();
        for (JavaClass type : required(classes)) {
            type.getFields().stream().filter(field -> field.getRawType().isEquivalentTo(Optional.class))
                    .forEach(field -> found.add(new Finding(key(type, field.getName()),
                            "an Optional field (a record component is one) at " + field.getSourceCodeLocation()
                                    + ": an Optional is the answer of a method")));
            Stream.concat(type.getMethods().stream(), type.getConstructors().stream())
                    .filter(unit -> !unit.getModifiers().contains(JavaModifier.SYNTHETIC))
                    .filter(unit -> unit.getRawParameterTypes().stream().anyMatch(p -> p.isEquivalentTo(Optional.class)))
                    .forEach(unit -> found.add(new Finding(key(unit), "an Optional parameter at " + unit.getSourceCodeLocation())));
        }
        return found;
    }

    /**
     * A call of {@code Optional.get()}.
     *
     * @param classes the production classes, at least one
     * @return the findings, keyed by {@code Class.member}
     */
    public static List<Finding> optionalGet(JavaClasses classes) {
        List<Finding> found = new ArrayList<>();
        for (JavaClass type : required(classes)) {
            for (JavaCodeUnit unit : type.getCodeUnits()) {
                unit.getMethodCallsFromSelf().stream()
                        .filter(call -> call.getTargetOwner().isEquivalentTo(Optional.class)
                                && "get".equals(call.getTarget().getName()))
                        .forEach(call -> found.add(new Finding(key(unit),
                                "Optional.get() at " + call.getSourceCodeLocation())));
            }
        }
        return found;
    }

    /**
     * A write of a file that a {@code @Transactional} method reaches through calls of the own classes: the file stays changed
     * when the commit fails. Taken as a write are the writing calls of {@code java.nio.file.Files}, the stream and writer
     * constructors that open a file, and what may open one to write although the class file cannot tell:
     * {@code Files.newByteChannel}, {@code FileChannel.open}, {@code AsynchronousFileChannel.open} and
     * {@code new RandomAccessFile}. A use of one of these that only reads is named in the allow list.
     *
     * @param code the production classes, and the packages of the own classes, whose calls are followed
     * @return the findings, keyed by the transactional method
     */
    public static List<Finding> fileWritesInTransactions(OwnCode code) {
        List<Finding> found = new ArrayList<>();
        for (JavaClass type : code.classes()) {
            for (JavaMethod method : type.getMethods()) {
                if (isTransactional(method)) {
                    Set<JavaCodeUnit> visited = new HashSet<>();
                    firstFileWrite(method, code, visited).ifPresent(write -> found.add(new Finding(key(method),
                            "a transaction that writes a file (" + write + "): the file stays changed when the commit fails")));
                }
            }
        }
        return found;
    }

    /**
     * A method that is a transaction: annotated {@code @Transactional} (or its class), or one that runs its work in a
     * {@code TransactionTemplate} ({@code execute}, {@code executeWithoutResult}): the calls of the lambda are attributed to the
     * method that holds it, so the writes in the lambda are found like those of an annotated method. This keeps the rule from
     * having a blind spot where {@link ArchitectureRules#noTransactionTemplate} is not applied.
     */
    private static boolean isTransactional(JavaMethod method) {
        return TRANSACTIONAL.stream().anyMatch(name -> method.isAnnotatedWith(name) || method.getOwner().isAnnotatedWith(name))
                || method.getMethodCallsFromSelf().stream().anyMatch(call -> TRANSACTION_TEMPLATE
                        .equals(call.getTargetOwner().getName()) && TEMPLATE_RUNS.contains(call.getTarget().getName()));
    }

    /** The first write of a file that the code unit makes or reaches through calls of the own classes. */
    private static Optional<String> firstFileWrite(JavaCodeUnit unit, OwnCode code, Set<JavaCodeUnit> visited) {
        if (!visited.add(unit)) {
            return Optional.empty();
        }
        for (JavaCall<?> call : unit.getCallsFromSelf()) {
            JavaClass owner = call.getTargetOwner();
            String name = call.getTarget().getName();
            if (owner.isEquivalentTo(Files.class) && FILE_WRITES.contains(name)
                    || (owner.isEquivalentTo(FileChannel.class) || owner.isEquivalentTo(AsynchronousFileChannel.class))
                            && "open".equals(name)) {
                return Optional.of(owner.getSimpleName() + "." + name + " at " + call.getSourceCodeLocation());
            }
            if ("<init>".equals(name) && (FILE_WRITING_CONSTRUCTORS.contains(owner.getName())
                    || printsIntoTheNamedFile(owner, call.getTarget().getRawParameterTypes()))) {
                return Optional.of("new " + owner.getSimpleName() + " at " + call.getSourceCodeLocation());
            }
            if (code.owns(owner.getName())) {
                Optional<String> inner = call.getTarget().resolveMember()
                        .flatMap(target -> firstFileWrite(target, code, visited));
                if (inner.isPresent()) {
                    return inner;
                }
            }
        }
        return Optional.empty();
    }

    /** Whether the constructor opens a file that it is given by name: the other ones write into a stream or writer. */
    private static boolean printsIntoTheNamedFile(JavaClass owner, List<JavaClass> parameters) {
        return (owner.isEquivalentTo(PrintWriter.class) || owner.isEquivalentTo(PrintStream.class)) && !parameters.isEmpty()
                && (parameters.getFirst().isEquivalentTo(String.class) || parameters.getFirst().isEquivalentTo(File.class));
    }

    /**
     * A {@code @Transactional} with one of the refused propagations, on a class or a method.
     *
     * @param classes the production classes, at least one
     * @param refused the names of the propagations (Spring {@code Propagation}, Jakarta {@code TxType}) that are refused, at
     *                least one
     * @return the findings, keyed by {@code Class} (class annotation) or {@code Class.method}
     */
    public static List<Finding> refusedPropagations(JavaClasses classes, Set<String> refused) {
        if (refused.isEmpty()) {
            throw new IllegalArgumentException("no propagation to refuse");
        }
        List<Finding> found = new ArrayList<>();
        for (JavaClass type : required(classes)) {
            propagationOf(type.getAnnotations(), refused).ifPresent(propagation -> found.add(new Finding(
                    nameOf(type), type.getName() + ": @Transactional with " + propagation + " at "
                            + type.getSourceCodeLocation())));
            for (JavaMethod method : type.getMethods()) {
                propagationOf(method.getAnnotations(), refused).ifPresent(propagation -> found.add(new Finding(key(method),
                        type.getName() + "." + method.getName() + ": @Transactional with " + propagation + " at "
                                + method.getSourceCodeLocation())));
            }
        }
        return found;
    }

    private static Optional<String> propagationOf(Set<? extends JavaAnnotation<?>> annotations, Set<String> refused) {
        for (JavaAnnotation<?> annotation : annotations) {
            if (!TRANSACTIONAL.contains(annotation.getRawType().getName())) {
                continue;
            }
            // Spring: propagation = Propagation.X; Jakarta: value = TxType.X
            for (String property : List.of("propagation", "value")) {
                if (annotation.tryGetExplicitlyDeclaredProperty(property).orElse("") instanceof JavaEnumConstant constant
                        && refused.contains(constant.name())) {
                    return Optional.of(constant.name());
                }
            }
        }
        return Optional.empty();
    }

    private static String key(JavaCodeUnit unit) {
        return key(unit.getOwner(), unit.getName());
    }

    private static String key(JavaClass owner, String member) {
        return nameOf(owner) + "." + member;
    }

    /** The binary name of the class without its package. */
    private static String nameOf(JavaClass type) {
        int packaged = type.getPackageName().length();
        return type.getName().substring(packaged == 0 ? 0 : packaged + 1);
    }

    private static JavaClasses required(JavaClasses classes) {
        if (classes.isEmpty()) {
            throw new IllegalArgumentException("no class to check");
        }
        return classes;
    }

    // ---------------------------------------------------------------- source rules

    /**
     * A source that holds a text that the pattern matches, comments and literals included, such as the name of a profile that
     * bypasses the product for tests. {@link SourceRules#forbiddenText} reports every such line of a list of files; this rule is
     * for one that a build allows file by file, with a reason for each.
     *
     * @param refused the pattern of the text, not empty
     * @param why     why the text may not be there, for the text of the failure
     * @param roots   folders or single files
     * @return the first finding of each file, keyed by the path of the file
     * @throws IllegalArgumentException when the pattern is empty or the roots hold no Java file
     */
    public static List<Finding> textInSources(Pattern refused, String why, Path... roots) {
        if (refused.pattern().isEmpty()) {
            throw new IllegalArgumentException("no text to look for");
        }
        List<Finding> found = new ArrayList<>();
        List<Path> files = SourceFiles.requiredJavaUnder(roots);
        Path base = SourceFiles.commonFolder(roots);
        for (Path file : files) {
            String text = SourceFiles.read(file);
            Matcher matcher = refused.matcher(text);
            if (matcher.find()) {
                found.add(new Finding(SourceFiles.key(base, file),
                        file + ":" + SourceFiles.lineOf(text, matcher.start()) + ": " + matcher.group() + ": " + why));
            }
        }
        return found;
    }

    /**
     * {@code a.equals(b)} where neither side is a literal, a constant or a class literal and the receiver is no type name.
     *
     * @param roots folders or single files
     * @return the first finding of each file, keyed by the path of the file
     * @throws IllegalArgumentException when the roots hold no Java file
     */
    public static List<Finding> variableEquals(Path... roots) {
        Map<Path, Finding> found = new LinkedHashMap<>();
        List<Path> files = SourceFiles.requiredJavaUnder(roots);
        Path base = SourceFiles.commonFolder(roots);
        for (Path file : files) {
            String text = CodingScan.blank(SourceFiles.read(file), true);
            Matcher matcher = EQUALS_CALL.matcher(text);
            while (matcher.find()) {
                String receiver = receiverBefore(text, matcher.start());
                String argument = argumentAfter(text, matcher.end());
                if (variable(receiver) && variable(argument)) {
                    found.putIfAbsent(file, new Finding(SourceFiles.key(base, file),
                            file + ":" + SourceFiles.lineOf(text, matcher.start()) + ": " + receiver + ".equals(" + argument
                                    + "): Objects.equals for two variables, == for an enum, a literal or a constant first"));
                }
            }
        }
        return List.copyOf(found.values());
    }

    /** Whether {@code expression} is not a literal, null, a number, a constant, a class literal or a type name. */
    private static boolean variable(String expression) {
        String text = expression.strip();
        if (text.isEmpty() || text.startsWith("\"") || text.startsWith("'") || "null".equals(text)
                || Character.isDigit(text.charAt(0)) || text.endsWith(".class")) {
            return false;
        }
        if (text.endsWith(")") || text.endsWith("]")) {
            return true;
        }
        String last = text.substring(text.lastIndexOf('.') + 1).strip();
        if (CONSTANT_NAME.matcher(last).matches()) {
            return false;
        }
        // a type name, qualified or not (Objects, java.util.Arrays): a variable or a field is written in lower case
        return last.isEmpty() || !Character.isUpperCase(last.charAt(0));
    }

    /** The receiver expression that ends just before the dot at {@code dot}. */
    private static String receiverBefore(String text, int dot) {
        int i = skipBlanksBack(text, dot - 1);
        while (i >= 0) {
            char c = text.charAt(i);
            if (c == ')' || c == ']') {
                i = skipBlanksBack(text, matching(text, i) - 1);
                // a call or an index follows a name; a parenthesized expression has no name before it
                if (i >= 0 && Character.isJavaIdentifierPart(text.charAt(i))) {
                    i = identifierStart(text, i);
                }
            } else if (c == '"') {
                i = i - 2;
            } else if (Character.isJavaIdentifierPart(c)) {
                i = identifierStart(text, i);
            } else {
                break;
            }
            int before = skipBlanksBack(text, i);
            if (before >= 0 && text.charAt(before) == '.') {
                i = skipBlanksBack(text, before - 1);
            } else {
                break;
            }
        }
        return text.substring(i + 1, dot).strip();
    }

    /** The first argument after the parenthesis that ends at {@code open} (the index after the parenthesis). */
    private static String argumentAfter(String text, int open) {
        int depth = 1;
        int i = open;
        while (i < text.length() && depth > 0) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            }
            i++;
        }
        return text.substring(open, Math.max(open, i - 1)).strip();
    }

    private static int skipBlanksBack(String text, int from) {
        int i = from;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        return i;
    }

    private static int identifierStart(String text, int from) {
        int i = from;
        while (i >= 0 && Character.isJavaIdentifierPart(text.charAt(i))) {
            i--;
        }
        return i;
    }

    /** The index of the bracket that opens the one at {@code close}. */
    private static int matching(String text, int close) {
        char closing = text.charAt(close);
        char opening = closing == ')' ? '(' : '[';
        int depth = 0;
        for (int i = close; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == closing) {
                depth++;
            } else if (c == opening) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return 0;
    }
}
