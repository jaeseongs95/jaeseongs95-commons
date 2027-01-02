// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.javasource;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.jaeseongs95.commons.javasource.JavaTestFinder.Framework;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.JavaTest;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.Run;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder.TestMarks;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The finder finds the tests that JUnit does: the sources of this test are compiled, and the tests that the finder reads from the
 * text are compared with the ones that JUnit discovers in the classes and runs.
 */
@VeridgerKind("UNIT")
class JavaScannerParityTest {

    private static final Map<String, String> SOURCES = new LinkedHashMap<>();

    static {
        SOURCES.put("src/test/java/demo/ShapesTest.java", """
                package demo;

                import java.util.List;
                import java.util.Map;
                import java.util.stream.Stream;
                import org.junit.jupiter.api.*;
                import org.junit.jupiter.api.extension.*;
                import org.junit.jupiter.params.ParameterizedTest;
                import org.junit.jupiter.params.provider.*;

                class ShapesTest {

                    enum Color { RED }

                    static Stream<Arguments> values() {
                        return Stream.of(Arguments.of(List.of("a"), new int[][] {{1}}, Map.entry("k", 1L), Color.RED, new String[0]));
                    }

                    @Test
                    void plain() {
                        String text = "@Test void notATest() {}"; // @Test void norThis() {}
                        assert !text.isEmpty();
                    }

                    @ParameterizedTest
                    @MethodSource("values")
                    void takes(List<String> items, final int[][] matrix, Map.Entry<String, Long> entry, Color color,
                            java.lang.String... rest) {
                    }

                    @RepeatedTest(2)
                    void repeated() {
                    }

                    @TestFactory
                    Stream<DynamicNode> dynamic() {
                        return Stream.of(DynamicTest.dynamicTest("one", () -> { }),
                                DynamicContainer.dynamicContainer("group",
                                        Stream.of(DynamicTest.dynamicTest("two", () -> { }))));
                    }

                    @TestTemplate
                    @ExtendWith(Twice.class)
                    void templated() {
                    }

                    static class Twice implements TestTemplateInvocationContextProvider {
                        @Override
                        public boolean supportsTestTemplate(ExtensionContext context) {
                            return true;
                        }

                        @Override
                        public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
                                ExtensionContext context) {
                            return Stream.of(new TestTemplateInvocationContext() { }, new TestTemplateInvocationContext() { });
                        }
                    }

                    @Test
                    @Disabled("not now")
                    void switchedOff() {
                    }

                    @Nested
                    class Inner {
                        @Test
                        void isInner() {
                        }

                        @Nested
                        @Disabled
                        class Deeper {
                            @Test
                            void isDeeper() {
                            }
                        }
                    }

                    static class Own {
                        @Test
                        void standsAlone() {
                        }
                    }
                }
                """);
        SOURCES.put("src/test/java/demo/base/StoreContract.java", """
                package demo.base;

                import org.junit.jupiter.api.*;
                import org.junit.jupiter.params.ParameterizedTest;
                import org.junit.jupiter.params.provider.ValueSource;

                public abstract class StoreContract<T, N extends Number> {
                    @Test public void roundTrips() { }
                    @Test public void isReplaced() { }
                    @ParameterizedTest @ValueSource(ints = 1) public <C extends Comparable<C>> void sorts(C one) { }
                    @ParameterizedTest @ValueSource(ints = 1) public void counts(N number) { }
                    @Nested public class WhenEmpty { @Test public void hasNothing() { } }
                }
                """);
        SOURCES.put("src/test/java/demo/DiskStoreTest.java", """
                package demo;

                import demo.base.*;
                import org.junit.jupiter.api.*;

                class DiskStoreTest extends StoreContract<String, Integer> {
                    @Test @Override public void isReplaced() { }
                }
                """);
        SOURCES.put("src/test/java/demo/MemoryStoreTest.java", """
                package demo;

                import org.junit.jupiter.api.Disabled;

                @Disabled
                class MemoryStoreTest extends demo.base.StoreContract<String, Integer> implements Closes {
                }
                """);
        SOURCES.put("src/test/java/demo/Closes.java", """
                package demo;

                interface Closes {
                    @org.junit.jupiter.api.Test default void closes() { }
                }
                """);
    }

    /** The segments of a unique id of JUnit Jupiter that stand for a method. */
    private static final Set<String> METHOD_SEGMENTS = Set.of("method", "test-template", "test-factory");

    @TempDir
    Path root;

    /** What a run of JUnit tells: its plan and the identifiers that it did not run because they are switched off. */
    private static final class Recording implements TestExecutionListener {

        private final Set<TestIdentifier> skipped = new HashSet<>();
        private @Nullable TestPlan plan;

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            plan = testPlan;
        }

        @Override
        public void executionSkipped(TestIdentifier identifier, String reason) {
            skipped.add(identifier);
            skipped.addAll(plan().getDescendants(identifier));
        }

        private TestPlan plan() {
            return Objects.requireNonNull(plan, "the run told no plan");
        }

        /** Each test method with its framework, its file and whether every run of it was skipped. */
        Map<String, String> methods() {
            Map<String, Boolean> disabled = new LinkedHashMap<>();
            Map<String, String> paths = new LinkedHashMap<>();
            plan().getRoots().stream().flatMap(top -> plan().getDescendants(top).stream())
                    .filter(identifier -> METHOD_SEGMENTS.contains(identifier.getUniqueIdObject().getLastSegment().getType()))
                    .forEach(identifier -> {
                        MethodSource source = (MethodSource) identifier.getSource().orElseThrow();
                        var method = source.getJavaMethod();
                        Class<?> declaring = method.getDeclaringClass();
                        String name = declaring.getName() + "." + method.getName() + Arrays.stream(method.getParameterTypes())
                                .map(Class::getSimpleName).collect(Collectors.joining(", ", "(", ")"));
                        while (declaring.getEnclosingClass() != null) {
                            declaring = declaring.getEnclosingClass();
                        }
                        paths.put(name, "src/test/java/" + declaring.getName().replace('.', '/') + ".java");
                        disabled.merge(name, skipped.contains(identifier), Boolean::logicalAnd);
                    });
            Map<String, String> methods = new LinkedHashMap<>();
            paths.forEach((name, path) -> methods.put(name, describe(Framework.JUNIT, path, disabled.get(name))));
            return methods;
        }
    }

    private static String describe(Framework framework, String path, boolean disabled) {
        return String.join(" | ", framework.name(), path, disabled ? "disabled" : "enabled");
    }

    // TODO-CASE the finder and a run of JUnit give the same test methods with the same paths and disabled state
    @Test
    @DisplayName("the finder and a run of the same Java tests by JUnit give the same names, paths and disabled state")
    void theFinderFindsTheTestsAsJUnitDoes() throws Exception {
        JavaTestFinder finder = new JavaTestFinder(
                SOURCES.entrySet().stream().map(file -> JavaSourceFile.parse(file.getValue(), file.getKey())).toList(),
                new TestMarks(Set.of("Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate"),
                        Set.of("Disabled"), Set.of()));
        Map<String, String> found = new LinkedHashMap<>();
        for (JavaTest test : finder.tests()) {
            Set<Run> runs = finder.runsOf(test);
            if (!runs.isEmpty()) {
                found.put(test.name(), describe(test.framework(), test.type().file().path(),
                        test.disabled() || runs.stream().allMatch(Run::disabled)));
            }
        }
        Path classes = compile();

        Recording recording = new Recording();
        Map<String, String> run;
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() }, before)) {
            thread.setContextClassLoader(loader);
            LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                    .configurationParameter("junit.jupiter.execution.parallel.enabled", "false")
                    .selectors(DiscoverySelectors.selectClasspathRoots(Set.of(classes))).build();
            // none of the listeners of the run around this one belongs to it
            Launcher launcher = LauncherFactory.create(LauncherConfig.builder()
                    .enableLauncherSessionListenerAutoRegistration(false)
                    .enableTestExecutionListenerAutoRegistration(false).build());
            launcher.execute(request, recording);
            run = recording.methods();
        } finally {
            thread.setContextClassLoader(before);
        }

        assertThat(found).containsKeys("demo.ShapesTest.takes(List, int[][], Entry, Color, String[])",
                "demo.ShapesTest$Inner$Deeper.isDeeper()", "demo.ShapesTest$Own.standsAlone()",
                "demo.base.StoreContract.sorts(Comparable)", "demo.base.StoreContract.counts(Number)",
                "demo.base.StoreContract$WhenEmpty.hasNothing()", "demo.DiskStoreTest.isReplaced()", "demo.Closes.closes()",
                "demo.ShapesTest.dynamic()", "demo.ShapesTest.templated()").hasSize(16);
        assertThat(run).containsExactlyInAnyOrderEntriesOf(found);
    }

    private Path compile() throws IOException {
        Path classes = Files.createDirectory(root.resolve("classes"));
        List<String> arguments = new ArrayList<>(List.of("-proc:none", "-encoding", "UTF-8",
                "-classpath", System.getProperty("java.class.path"), "-d", classes.toString()));
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
            Path file = root.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            arguments.add(Files.writeString(file, source.getValue(), StandardCharsets.UTF_8).toString());
        }
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)))
                .as("exit of the compiler").isZero();
        return classes;
    }
}
