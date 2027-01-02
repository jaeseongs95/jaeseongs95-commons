// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.javasource;

import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Annotation;
import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Method;
import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Type;
import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Value;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The tests of a set of Java sources (JUnit 5 and 4, TestNG), as a run of all of them would find them: which methods are tests,
 * which classes run each of them, and what their annotations say. A superclass is looked up among the files given, so a class
 * whose superclass is not one of them has nothing from it.
 *
 * <p>A test is a method where it is declared. A method that no class can run (a private one, or one of an inner class that is not
 * {@code @Nested}) has no run. An abstract class or an interface that no class among the files runs has a run of its own, which
 * is not {@linkplain Run#known() known}.
 *
 * <p>The test frameworks find tests by reflection in compiled classes that they load; this one reads the sources alone, so that
 * nothing of them has to compile or run.
 */
public final class JavaTestFinder {

    private static final String VALUE = "value";
    private static final Set<String> NOT_RUN = Set.of("private", "static");

    /** The package of the annotations of TestNG: a test annotation of it, imported or qualified, makes a TestNG test. */
    private static final String TESTNG_ANNOTATIONS = "org.testng.annotations.";
    private static final Set<String> TESTNG_IMPORTS = Set.of(TESTNG_ANNOTATIONS + "Test", TESTNG_ANNOTATIONS + "*");

    /** The framework that runs a test. */
    public enum Framework {
        /** JUnit 5 or 4. */
        JUNIT,
        /** TestNG. */
        TESTNG
    }

    /**
     * The annotations that the finder goes by, each by its simple name.
     *
     * @param tests those with which a framework runs a method, such as {@code Test}; they also tell the framework
     * @param disabled those that switch a method or a class off
     * @param alsoTests further ones that make a method a test and say nothing about its framework, such as an annotation of a
     *     project that stands on every one of its tests
     */
    public record TestMarks(Set<String> tests, Set<String> disabled, Set<String> alsoTests) {

        /** Keeps its own copies, which cannot be changed. */
        public TestMarks {
            tests = Set.copyOf(tests);
            disabled = Set.copyOf(disabled);
            alsoTests = Set.copyOf(alsoTests);
        }
    }

    /**
     * One way in which a type is run.
     *
     * @param top the outermost class of the run; in a run that is not known, the type that would be extended
     * @param disabled whether a class of the run is switched off
     * @param known whether a class that runs the type is among the files
     */
    public record Run(Type top, boolean disabled, boolean known) {
    }

    /**
     * A test method.
     *
     * @param type the type that declares it
     * @param method the method
     * @param runners the types that run it, those that inherit it included
     * @param framework the framework, as its test annotation tells it; JUnit when no annotation does
     * @param disabled whether the method itself is switched off; a run may also be, see {@link Run#disabled()}
     */
    public record JavaTest(Type type, Method method, List<Type> runners, Framework framework, boolean disabled) {

        /** Keeps its own copy of the runners, which cannot be changed. */
        public JavaTest {
            runners = List.copyOf(runners);
        }

        /**
         * The name of the test: the binary name of its type, a {@code .} and the signature of the method.
         *
         * @return the name
         */
        public String name() {
            return type.binaryName() + "." + method.signature();
        }

        /**
         * The text of {@code @DisplayName}.
         *
         * @return the text, or null when there is none or only a compiler can tell it
         */
        public @Nullable String displayName() {
            Annotation annotation = method.annotation("DisplayName");
            List<Value> values = annotation == null ? List.of() : annotation.valuesOf(VALUE);
            return values.isEmpty() ? null : values.getFirst().text();
        }
    }

    private final TestMarks marks;
    private final Map<String, List<Type>> typesByName = new HashMap<>();
    private final Map<Type, Type> superclasses = new HashMap<>();
    private final Map<Type, List<Type>> interfaces = new HashMap<>();
    private final Map<Type, List<Type>> subtypes = new HashMap<>();
    private final Map<Type, List<Type>> runners = new HashMap<>();
    private final Map<Type, Set<Run>> runs = new HashMap<>();
    private final List<JavaTest> tests = new ArrayList<>();

    /**
     * Finds the tests of the files.
     *
     * @param files the sources that are looked at together
     * @param marks the annotations that make a method a test or switch it off
     */
    public JavaTestFinder(List<JavaSourceFile> files, TestMarks marks) {
        this.marks = marks;
        List<Type> types = files.stream().flatMap(file -> file.types().stream()).toList();
        types.forEach(type -> typesByName.computeIfAbsent(type.canonicalName(), _ -> new ArrayList<>()).add(type));
        types.forEach(this::resolveSupertypes);
        types.forEach(type -> runners.put(type, runnersOf(type)));
        resolveRuns(types);
        for (JavaSourceFile file : files) {
            file.types().stream().flatMap(type -> type.methods().stream().filter(this::isTest)
                            .map(method -> test(type, method)))
                    .sorted(Comparator.comparingInt(test -> test.method().declaration().start())).forEach(tests::add);
        }
    }

    /**
     * Every test method, also one that no class runs.
     *
     * @return the tests in the order of the files and of their text
     */
    public List<JavaTest> tests() {
        return List.copyOf(tests);
    }

    /**
     * The runs of a test.
     *
     * @param test one of {@link #tests()}
     * @return the runs; none when no class runs it
     */
    public Set<Run> runsOf(JavaTest test) {
        Set<Run> found = new LinkedHashSet<>();
        test.runners().forEach(runner -> found.addAll(runsBy(runner)));
        return found;
    }

    /**
     * The runs in which a type itself is run.
     *
     * @param type a type of the files
     * @return the runs; none for a private class and for an inner class that is not {@code @Nested}
     */
    public Set<Run> runsBy(Type type) {
        if (type.isConcrete() && type.isPrivate()) {
            return Set.of();
        }
        Type outer = type.outer();
        if (outer == null || !type.isInner()) {
            boolean disabled = false;
            for (Type around = type; around != null; around = around.outer()) {
                disabled |= isDisabled(around.annotations());
            }
            return Set.of(new Run(type.top(), disabled, type.isConcrete()));
        }
        if (type.annotation("Nested") == null && !importsTestNg(type.file())) {
            return Set.of();
        }
        Set<Run> nested = new LinkedHashSet<>();
        for (Run run : List.copyOf(runs.get(outer))) {
            nested.add(new Run(run.top, run.disabled || isDisabled(type.annotations()), run.known && type.isConcrete()));
        }
        return nested;
    }

    /**
     * The annotation of a type or, as an {@code @Inherited} one, of its nearest superclass that has it.
     *
     * @param type a type of the files
     * @param annotation the simple name of the annotation
     * @return the annotation, or null when neither the type nor a superclass among the files has it
     */
    public @Nullable Annotation inherited(Type type, String annotation) {
        Set<Type> seen = new HashSet<>();
        for (Type current = type; current != null && seen.add(current); current = superclasses.get(current)) {
            Annotation found = current.annotation(annotation);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * The first superclass of a type that is not among the files.
     *
     * @param type a type of the files
     * @return its name as the source writes it, or null when every superclass is among the files
     */
    public @Nullable String unknownSuperclass(Type type) {
        Set<Type> seen = new HashSet<>();
        Type last = type;
        while (seen.add(last) && superclasses.containsKey(last)) {
            last = superclasses.get(last);
        }
        return superclasses.containsKey(last) ? null : last.superclass();
    }

    private JavaTest test(Type type, Method method) {
        List<Type> running = runners.get(type).stream()
                .filter(runner -> declaring(runner, method.signature()) == type).toList();
        Annotation testNg = method.annotation("Test");
        boolean disabled = isDisabled(method.annotations())
                || testNg != null && testNg.valuesOf("enabled").stream().anyMatch(value -> "false".equals(value.written()));
        return new JavaTest(type, method, running, framework(type, method), disabled);
    }

    private Framework framework(Type type, Method method) {
        for (Annotation annotation : method.annotations()) {
            if (marks.tests().contains(annotation.simpleName())) {
                boolean testNg = annotation.name().contains(".") ? annotation.name().startsWith(TESTNG_ANNOTATIONS)
                        : "Test".equals(annotation.name()) && importsTestNg(type.file());
                return testNg ? Framework.TESTNG : Framework.JUNIT;
            }
        }
        return Framework.JUNIT;
    }

    private boolean isTest(Method method) {
        return method.hasBody() && method.modifiers().stream().noneMatch(NOT_RUN::contains) && method.annotations().stream()
                .map(Annotation::simpleName)
                .anyMatch(name -> marks.tests().contains(name) || marks.alsoTests().contains(name));
    }

    private static boolean importsTestNg(JavaSourceFile file) {
        return file.imports().stream().anyMatch(TESTNG_IMPORTS::contains);
    }

    private boolean isDisabled(List<Annotation> annotations) {
        return annotations.stream().anyMatch(annotation -> marks.disabled().contains(annotation.simpleName()));
    }

    // --- the types

    private void resolveSupertypes(Type type) {
        String written = type.superclass();
        Type superclass = written == null ? null : resolve(type, written);
        if (superclass != null) {
            superclasses.put(type, superclass);
            subtypes.computeIfAbsent(superclass, _ -> new ArrayList<>()).add(type);
        }
        List<Type> found = type.interfaces().stream().map(name -> resolve(type, name)).filter(Objects::nonNull).toList();
        interfaces.put(type, found);
        found.forEach(superinterface -> subtypes.computeIfAbsent(superinterface, _ -> new ArrayList<>()).add(type));
    }

    /** The type that the header of {@code from} means by {@code written}, or null when it is not among the files. */
    private @Nullable Type resolve(Type from, String written) {
        JavaSourceFile file = from.file();
        int dot = written.indexOf('.');
        String first = dot < 0 ? written : written.substring(0, dot);
        String rest = dot < 0 ? "" : written.substring(dot);
        List<String> candidates = new ArrayList<>();
        for (Type scope = from.outer(); scope != null; scope = scope.outer()) {
            candidates.add(scope.canonicalName() + "." + written);
        }
        file.imports().stream().filter(name -> name.endsWith("." + first)).forEach(name -> candidates.add(name + rest));
        candidates.add(file.packageName().isEmpty() ? written : file.packageName() + "." + written);
        file.imports().stream().filter(name -> name.endsWith(".*"))
                .forEach(name -> candidates.add(name.substring(0, name.length() - 1) + written));
        candidates.add(written);
        for (String candidate : candidates) {
            List<Type> found = typesByName.get(candidate);
            if (found != null) {
                return nearest(found, file);
            }
        }
        return null;
    }

    /** The one of several types with one name (in two modules) whose file has the most folders in common with {@code file}. */
    private static Type nearest(List<Type> types, JavaSourceFile file) {
        Type nearest = types.getFirst();
        for (Type type : types) {
            if (commonFolders(type.file(), file) > commonFolders(nearest.file(), file)) {
                nearest = type;
            }
        }
        return nearest;
    }

    private static int commonFolders(JavaSourceFile one, JavaSourceFile other) {
        Path a = Path.of(one.path());
        Path b = Path.of(other.path());
        int common = 0;
        while (common < Math.min(a.getNameCount(), b.getNameCount())
                && Objects.equals(a.getName(common), b.getName(common))) {
            common++;
        }
        return common;
    }

    /** The concrete classes that are or extend {@code type}; the type itself when there is none. */
    private List<Type> runnersOf(Type type) {
        Set<Type> seen = new LinkedHashSet<>(List.of(type));
        Deque<Type> left = new ArrayDeque<>(seen);
        while (!left.isEmpty()) {
            subtypes.getOrDefault(left.remove(), List.of()).stream().filter(seen::add).forEach(left::add);
        }
        List<Type> concrete = seen.stream().filter(Type::isConcrete).toList();
        return concrete.isEmpty() ? List.of(type) : concrete;
    }

    /**
     * Finds the runs of every type. The runs of an inner class are the ones of the class around it, whose subclasses run it too,
     * and those may be inner classes themselves; so they are looked for again until nothing is new.
     */
    private void resolveRuns(List<Type> types) {
        types.forEach(type -> runs.put(type, new LinkedHashSet<>()));
        boolean found = true;
        while (found) {
            found = false;
            for (Type type : types) {
                for (Type runner : runners.get(type)) {
                    found |= runs.get(type).addAll(runsBy(runner));
                }
            }
        }
    }

    /** The type whose method an object of {@code type} runs for {@code signature}: a class goes before an interface. */
    private @Nullable Type declaring(Type type, String signature) {
        Set<Type> seen = new LinkedHashSet<>();
        for (Type current = type; current != null && seen.add(current); current = superclasses.get(current)) {
            if (current.declares(signature)) {
                return current;
            }
        }
        Deque<Type> left = new ArrayDeque<>(seen);
        while (!left.isEmpty()) {
            for (Type superinterface : interfaces.get(left.remove())) {
                if (superinterface.declares(signature)) {
                    return superinterface;
                }
                if (seen.add(superinterface)) {
                    left.add(superinterface);
                }
            }
        }
        return null;
    }
}
