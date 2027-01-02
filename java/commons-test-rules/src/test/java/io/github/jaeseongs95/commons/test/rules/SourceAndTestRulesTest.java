// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules of the environment of child processes, of package annotations and of the sources of tests. */
@VeridgerKind("UNIT")
class SourceAndTestRulesTest {

    // TODO-CASE a change of the plain environment map is found in every written form and a helper call, a text or a comment is not
    @Test
    void aPlainChangeOfTheEnvironmentIsFound(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("Sample.java"), """
                class Sample {
                    void plain() {
                        builder.environment().put("A", "1");
                        /* why */ builder.environment()
                                .putAll(env);
                        List.of("X").forEach(builder.environment()::remove);
                    }
                    /** {@code builder.environment().put} */
                    void shared() {
                        ChildEnvironment.put(builder.environment(), "A", "1");
                        ChildEnvironment.remove(builder.environment(), "X");
                        builder.environment().get("A");
                        String code = "builder.environment().put(\\"A\\", x)"; // builder.environment().remove("A")
                    }
                }
                """);

        assertThat(SourceRules.directEnvironmentChanges(dir)).extracting(place -> place.substring(place.indexOf(".java:")))
                .containsExactly(".java:3: builder.environment().put", ".java:4: builder.environment().putAll",
                        ".java:6: builder.environment().remove");
        assertThatThrownBy(() -> SourceRules.directEnvironmentChanges(Files.createDirectory(dir.resolve("empty"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a package without the annotation, or with it in a comment only, is found
    @Test
    void aPackageWithoutTheAnnotationIsFound(@TempDir Path root) throws IOException {
        write(root, "a/src/main/java/p/package-info.java", "/** Text. */\n@NullMarked\npackage p;\n");
        write(root, "a/src/main/java/p/A.java", "package p;\n");
        write(root, "a/src/test/java/p/ATest.java", "package p;\n");
        write(root, "b/src/main/java/q/package-info.java", "// @NullMarked\npackage q;\n");
        write(root, "c/src/main/java/s/package-info.java", "/*\n@NullMarked\npackage s;\n*/\npackage s;\n");
        write(root, "c/src/main/java/t/package-info.java", "@org.jspecify.annotations.NullMarked\npackage t;\n");

        assertThat(SourceRules.packagesWithoutAnnotation("org.jspecify.annotations.NullMarked", root.resolve("a/src/main/java"),
                root.resolve("a/src/test/java"), root.resolve("b/src/main/java"), root.resolve("c/src/main/java")))
                .containsExactlyInAnyOrder(root.resolve("a/src/test/java/p").toString(),
                        root.resolve("b/src/main/java/q").toString(), root.resolve("c/src/main/java/s").toString());
        assertThatThrownBy(() -> SourceRules.packagesWithoutAnnotation("NullMarked", root))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a change of JVM state without a declaration is found and a declared, allowed or reading test is not
    @Test
    void aChangeOfTheJvmIsDeclared(@TempDir Path dir) throws IOException {
        Path changes = Files.writeString(dir.resolve("Changes.java"), """
                @ExtendWith(OutputCaptureExtension.class)
                @IsolatedSomething
                // @Isolated
                class Changes {
                    void run() {
                        System.setProperty("a", "b");
                        TimeZone.setDefault(utc);
                        logger.setLevel(Level.DEBUG);
                        System.clearProperty("a");
                        System.setOut(capture);
                        Locale.setDefault(Locale.ROOT);
                        Security.insertProviderAt(provider, 1);
                        root.addAppender(appender);
                        DriverManager.registerDriver(driver);
                        System.getProperty("a");
                        Locale.getDefault();
                    }
                }
                """);
        Files.writeString(dir.resolve("Alone.java"), """
                @Isolated("why")
                class Alone {
                    void run() { System.setProperty("a", "b"); }
                }
                """);
        Files.writeString(dir.resolve("Declared.java"), """
                @org.junit.jupiter.api.parallel.ResourceLock("system properties")
                class Declared {
                    void run() { System.clearProperty("a"); }
                }
                """);
        Files.writeString(dir.resolve("Reads.java"), """
                // @Isolated
                class Reads {
                    String s = System.getProperty("a") + "System.setProperty(x)";
                }
                """);

        assertThat(TestRules.undeclaredJvmState(List.of(dir), Set.of())).containsExactly(changes + ": [1: OutputCaptureExtension.class, "
                + "6: System.setProperty, 7: TimeZone.setDefault, 8: logger.setLevel, 9: System.clearProperty, 10: System.setOut, "
                + "11: Locale.setDefault, 12: Security.insertProviderAt, 13: root.addAppender, 14: DriverManager.registerDriver]");
        assertThat(TestRules.undeclaredJvmState(List.of(dir), Set.of(changes))).isEmpty();
        assertThatThrownBy(() -> TestRules.undeclaredJvmState(List.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE an order of tests and a changing static field are found, and the order of beans, a final field or a text is not
    @Test
    void noTestStartsFromWhatAnotherLeft(@TempDir Path dir) throws IOException {
        Path carried = Files.writeString(dir.resolve("Carried.java"), """
                import org.junit.jupiter.api.Order;
                import org.junit.jupiter.api.TestMethodOrder;
                @org.junit.jupiter.api.TestClassOrder(ClassOrderer.OrderAnnotation.class)
                class Carried {
                    private static boolean filled;
                    static Map<String, Integer> seen = new HashMap<>();
                }
                """);
        Path clean = Files.writeString(dir.resolve("Clean.java"), """
                import org.junit.jupiter.api.Test;
                import org.springframework.core.annotation.Order;
                class Clean {
                    private static final int ROWS = 5;
                    @TempDir
                    private static Path work;
                    static int counted() {
                        int here = 0; // static int there;
                        return here;
                    }
                    String text = "static int inText;";
                }
                """);

        assertThat(TestRules.orderedTests(List.of(carried))).containsExactly(carried + ":1: org.junit.jupiter.api.Order",
                carried + ":2: org.junit.jupiter.api.TestMethodOrder", carried + ":3: org.junit.jupiter.api.TestClassOrder",
                carried + ":5: private static boolean filled;", carried + ":6: static Map<String, Integer> seen = new HashMap<>();");
        assertThat(TestRules.orderedTests(List.of(clean))).isEmpty();
        assertThatThrownBy(() -> TestRules.orderedTests(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    private static void write(Path root, String file, String text) throws IOException {
        Path path = root.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }
}
