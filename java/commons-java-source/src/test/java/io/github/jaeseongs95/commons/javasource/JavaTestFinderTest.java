// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.javasource;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Annotation;
import io.github.jaeseongs95.commons.javasource.JavaSourceFile.Type;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.Framework;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.JavaTest;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.Run;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.TestMarks;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Which methods of a set of Java sources are tests and which classes run them; the agreement with JUnit is tested by
 * {@link JavaScannerParityTest}. {@code @Kind} stands for an annotation that a caller reads from the class of a run.
 */
@VeridgerKind("UNIT")
class JavaTestFinderTest {

    private static final Set<String> TESTS = Set.of("Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate");
    private static final TestMarks MARKS = new TestMarks(TESTS, Set.of("Disabled", "Ignore"), Set.of("Numbered"));

    /** The finder of the files, given as a path and its source in turn. */
    private static JavaTestFinder finder(String... pathsAndSources) {
        List<JavaSourceFile> files = new ArrayList<>();
        for (int i = 0; i < pathsAndSources.length; i += 2) {
            files.add(JavaSourceFile.parse(pathsAndSources[i + 1], pathsAndSources[i]));
        }
        return new JavaTestFinder(files, MARKS);
    }

    private static String kind(JavaTestFinder finder, Type type) {
        Annotation kind = finder.inherited(type, "Kind");
        return kind == null ? "none" : Objects.requireNonNull(kind.valuesOf("value").getFirst().text());
    }

    /**
     * Each test that some class runs, as its name, the kind of the class of a run and, when it or all its runs are switched off, a
     * mark; a test whose runs have two kinds stands twice.
     */
    private static List<String> tests(String... pathsAndSources) {
        JavaTestFinder finder = finder(pathsAndSources);
        List<String> found = new ArrayList<>();
        for (JavaTest test : finder.tests()) {
            Set<Run> runs = finder.runsOf(test);
            boolean disabled = test.disabled() || runs.stream().allMatch(Run::disabled);
            runs.stream().map(run -> kind(finder, run.top())).distinct()
                    .forEach(kind -> found.add(test.name() + " " + kind + (disabled ? " disabled" : "")));
        }
        return found;
    }

    // TODO-CASE the framework comes from the test annotation, TestNG by import or by qualified name and else JUnit
    @Test
    @DisplayName("the framework comes from the test annotation: TestNG by import or by qualified name, else JUnit")
    void theFrameworkComesFromTheTestAnnotation() {
        String body = " class A { @Test void x() {} @org.testng.annotations.Test void y() {} "
                + "@org.junit.jupiter.api.Test void z() {} }";
        assertThat(finder("A.java", "import org.junit.Test; import org.testng.Assert;" + body).tests())
                .extracting(JavaTest::framework).containsExactly(Framework.JUNIT, Framework.TESTNG, Framework.JUNIT);
        for (String imported : List.of("Test", "*")) {
            assertThat(finder("A.java", "import org.testng.annotations." + imported + ";" + body).tests())
                    .extracting(JavaTest::framework).containsExactly(Framework.TESTNG, Framework.TESTNG, Framework.JUNIT);
        }
    }

    // TODO-CASE private, static and bodiless methods and those of classes that no run finds are no tests
    @Test
    @DisplayName("a method that a run would not find is no test: private, static, without a body, of a private class or of an inner "
            + "class that is not @Nested")
    void whatNoRunFindsIsNoTest() {
        assertThat(tests("A.java", """
                @Kind("UNIT") class A {
                    @Test private void hidden() {}
                    @Test static void ofTheClass() {}
                    void plain() {}
                    @BeforeEach void setUp() {}
                    @Test void runs() {}
                    class Inner { @Test void inner() {} }
                    @Nested class Nested1 { @Test void nested() {} }
                    static class Own { @Test void own() {} }
                    private static class Hidden { @Test void hidden() {} }
                }
                """)).containsExactly("A.runs() UNIT", "A$Nested1.nested() UNIT", "A$Own.own() UNIT");
        assertThat(tests("I.java", "interface I { @Test void declared(); } class C implements I { public void declared() {} }"))
                .isEmpty();
    }

    // TODO-CASE only the annotations of the marks make a method a test, the further ones included
    @Test
    @DisplayName("a method is a test only with an annotation of the marks: one of the tests, or one that stands on tests besides")
    void onlyTheMarksMakeATest() {
        String source = "class A { @FastTest @Numbered void also() {} @FastTest void unknown() {} @Test void plain() {} }";

        assertThat(finder("A.java", source).tests()).extracting(JavaTest::name).containsExactly("A.also()", "A.plain()");
        assertThat(finder("A.java", source).tests().getFirst().framework()).isEqualTo(Framework.JUNIT);
        assertThat(new JavaTestFinder(List.of(JavaSourceFile.parse(source, "A.java")),
                new TestMarks(Set.of("FastTest"), Set.of(), Set.of())).tests()).extracting(JavaTest::name)
                .containsExactly("A.also()", "A.unknown()");
    }

    // TODO-CASE a test is disabled when every class that runs it is, by an annotation on method, class or a class around
    @Test
    @DisplayName("a test is disabled when every class that runs it is, by an annotation on the method, the class or a class around")
    void disabledTests() {
        assertThat(tests("A.java", """
                @Kind("UNIT") class A {
                    @Test @Disabled("later") void method() {}
                    @Ignore @Test void ignored() {}
                    @Test(enabled = false) void notEnabled() {}
                    @Test(enabled = true) void enabled() {}
                    @Disabled @Nested class In { @Nested class Deep { @Test void deep() {} } }
                }
                @Kind("UNIT") abstract class Base { @Test void inherited() {} }
                @Disabled class Off extends Base { @Test void off() {} }
                class On extends Base { @Test void on() {} }
                """)).containsExactly("A.method() UNIT disabled", "A.ignored() UNIT disabled", "A.notEnabled() UNIT disabled",
                "A.enabled() UNIT", "A$In$Deep.deep() UNIT disabled", "Base.inherited() UNIT", "Off.off() UNIT disabled",
                "On.on() UNIT");
    }

    static Stream<Arguments> waysToNameASuperclass() {
        String base = "package demo.base; @Kind(\"E2E\") abstract public class Base { @Test public void t() {} "
                + "public static abstract class In { @Test public void in() {} } }";
        return Stream.of(
                Arguments.of("an import", base, "package demo; import demo.base.Base; %s extends Base {}", "demo.base.Base.t()"),
                Arguments.of("an import of the package", base, "package demo; import demo.base.*; %s extends Base {}",
                        "demo.base.Base.t()"),
                Arguments.of("the qualified name", base, "package demo; %s extends demo.base.Base {}", "demo.base.Base.t()"),
                Arguments.of("the package of both", base, "package demo.base; %s extends Base {}", "demo.base.Base.t()"),
                Arguments.of("a type in an imported one", base, "package demo; import demo.base.Base; %s extends Base.In {}",
                        "demo.base.Base$In.in()"),
                Arguments.of("an imported type of another one", base, "package demo; import demo.base.Base.In; %s extends In {}",
                        "demo.base.Base$In.in()"),
                Arguments.of("type arguments", "package demo; abstract class Base<T> { @Test void t() {} }",
                        "package demo; %s extends Base<java.util.List<String>> {}", "demo.Base.t()"),
                Arguments.of("an interface", "package demo; interface Base { @Test default void t() {} }",
                        "package demo; %s implements Base, Other {}", "demo.Base.t()"));
    }

    // TODO-CASE a superclass is found by the name the source gives it and its tests are run by the subclass
    @ParameterizedTest(name = "{0}")
    @MethodSource("waysToNameASuperclass")
    @DisplayName("a superclass is found by the name that the source gives it, and its tests are run by the subclass")
    void superclassesAreFound(String way, String base, String subclass, String expected) {
        assertThat(tests("base/Base.java", base, "sub/Sub.java", subclass.formatted("@Kind(\"INT\") class Sub"))).as(way)
                .contains(expected + " INT");
    }

    // TODO-CASE of two classes with one name a class extends the one whose path is nearest
    @Test
    @DisplayName("of two classes with one name in two modules, a class extends the one of its own module")
    void theSuperclassOfTheSameModule() {
        String sub = "package demo; class %s extends Base {}";
        assertThat(tests("one/src/demo/Base.java", "package demo; @Kind(\"INT\") abstract class Base { @Test void one() {} }",
                "two/src/demo/Base.java", "package demo; @Kind(\"E2E\") abstract class Base { @Test void two() {} }",
                "one/src/demo/OneTest.java", sub.formatted("OneTest"), "two/src/demo/TwoTest.java", sub.formatted("TwoTest")))
                .containsExactly("demo.Base.one() INT", "demo.Base.two() E2E");
    }

    // TODO-CASE a method that a subclass overrides is not run by that subclass
    @Test
    @DisplayName("a method that a subclass overrides is not run by it; the subclass runs its own")
    void overriddenMethods() {
        assertThat(tests("A.java", """
                abstract class Base { @Test void kept() {} @Test void replaced() {} @Test void switchedOff() {} }
                @Kind("INT") class One extends Base { @Test @Override void replaced() {} @Override void switchedOff() {} }
                """)).containsExactly("Base.kept() INT", "One.replaced() INT");
    }

    // TODO-CASE the nested classes of a superclass are run by each of its subclasses
    @Test
    @DisplayName("the nested classes of a superclass are run by its subclasses")
    void inheritedNestedClasses() {
        assertThat(tests("A.java", """
                abstract class Base { @Nested class In { @Test void t() {} } }
                @Kind("INT") class One extends Base { }
                @Kind("UNIT") class Two extends Base { }
                """)).containsExactly("Base$In.t() INT", "Base$In.t() UNIT");
    }

    // TODO-CASE a nested class inherits annotations from its superclass apart from those of its outermost class
    @Test
    @DisplayName("a nested class has the annotations of its superclass, which may differ from those of the class of the run")
    void aNestedClassThatInheritsAnotherKind() {
        String source = """
                @Kind("INT") abstract class Contract { @Test void t() {} }
                @Kind("UNIT") class A { @Nested class In extends Contract { } }
                """;
        JavaTestFinder finder = finder("A.java", source);

        assertThat(tests("A.java", source)).containsExactly("Contract.t() UNIT");
        Type nested = finder.tests().getFirst().runners().getFirst();
        assertThat(nested.binaryName()).isEqualTo("A$In");
        assertThat(kind(finder, nested)).isEqualTo("INT");
    }

    // TODO-CASE an abstract class that no file extends has a run of its own that is not known
    @Test
    @DisplayName("an abstract class that no file extends has a run of its own, which is not known")
    void abstractClassesThatNothingRuns() {
        JavaTestFinder finder = finder("A.java", "@Kind(\"INT\") abstract class Base { @Test void t() {} }");

        assertThat(finder.runsOf(finder.tests().getFirst())).singleElement().satisfies(run -> {
            assertThat(run.known()).isFalse();
            assertThat(run.top().binaryName()).isEqualTo("Base");
            assertThat(run.top().isConcrete()).isFalse();
        });
    }

    // TODO-CASE the first superclass that is not among the files is named
    @Test
    @DisplayName("the first superclass that is not among the files is named")
    void aSuperclassThatIsNotAmongTheFiles() {
        JavaTestFinder finder = finder("A.java", "class A extends Middle { @Test void t() {} } class Middle extends lib.Base {}");
        Type a = finder.tests().getFirst().type();

        assertThat(finder.unknownSuperclass(a)).isEqualTo("lib.Base");
        assertThat(finder.inherited(a, "Kind")).isNull();
    }

    // TODO-CASE classes that extend each other or themselves in a circle end the search
    @Test
    @DisplayName("classes that extend each other or themselves in a circle end the search")
    void circles() {
        String source = """
                class A extends B { @Test void a() {} } class B extends A { }
                class C extends C { @Test void c() {} @Nested class In extends C { @Test void in() {} } }
                interface I extends I { @Test default void i() {} }
                """;
        JavaTestFinder finder = finder("A.java", source);

        assertThat(tests("A.java", source)).containsExactly("A.a() none", "C.c() none", "I.i() none");
        assertThat(finder.unknownSuperclass(finder.tests().getFirst().type())).isNull();
    }

    // TODO-CASE the display name of a test is read where its text can be
    @ParameterizedTest
    @ValueSource(strings = {"@DisplayName(\"Adds an item\")", "@org.junit.jupiter.api.DisplayName(NAME)",
            "@DisplayName(\"Adds \" + \"an item\")"})
    @DisplayName("the display name of a test is read where its text can be")
    void displayNames(String annotation) {
        JavaTestFinder finder = finder("A.java", "class A { static final String NAME = \"Adds an item\"; "
                + annotation + " @Test void t() {} @Test void u() {} @Test @DisplayName(Other.NAME) void v() {} }");

        assertThat(finder.tests()).extracting(JavaTest::displayName).containsExactly("Adds an item", null, null);
    }
}
