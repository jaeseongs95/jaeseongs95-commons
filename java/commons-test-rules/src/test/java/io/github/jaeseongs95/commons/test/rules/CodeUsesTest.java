// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the code of a source names, by the forms in which a rule has to find it. */
@VeridgerKind("UNIT")
class CodeUsesTest {

    @TempDir
    Path folder;

    private List<String> found(String pattern, String source) throws IOException {
        Path file = Files.writeString(folder.resolve("Sample.java"), source);
        return CodeUses.in(List.of(file), Pattern.compile(pattern)).getOrDefault(file, List.of()).stream()
                .map(CodeUses.Use::toString).toList();
    }

    // TODO-CASE A pause is found however it is called, imported and laid out, and text and comments are not.
    @Test
    void everyFormOfACallIsFound() throws IOException {
        assertThat(found("(?:.*\\.)?(?:Thread\\.sleep|TimeUnit\\.[^.]+\\.sleep|LockSupport\\.park(?:Nanos|Until)?)", """
                import static java.lang.Thread.sleep;
                import static java.util.concurrent.TimeUnit.MILLISECONDS;
                import static java.util.concurrent.locks.LockSupport.*;
                class Sample {
                    void pauses() {
                        // a comment with \"""
                        Thread.sleep(20);
                        String block = \"""
                            Thread.sleep(20);
                            \"""; Thread.sleep(21);
                        /* why */ Thread.sleep(22);
                        Thread
                                .sleep(Duration.ofMillis(5));
                        Runnable r = () -> later(Thread::sleep);
                        TimeUnit.MILLISECONDS.sleep(5);
                        sleep(5);
                        MILLISECONDS.sleep(5);
                        parkNanos(100);
                    }
                    /**
                     * {@code Thread.sleep(20)}
                     */
                    void waits() {
                        Waiting.until(Duration.ofSeconds(1), () -> true);
                        String code = "Thread.sleep(20)"; // Thread.sleep(20)
                    }
                }
                """)).containsExactly("7: Thread.sleep", "10: Thread.sleep", "11: Thread.sleep", "12: Thread.sleep",
                "14: Thread.sleep", "15: TimeUnit.MILLISECONDS.sleep", "16: java.lang.Thread.sleep",
                "17: java.util.concurrent.TimeUnit.MILLISECONDS.sleep", "18: java.util.concurrent.locks.LockSupport.parkNanos");
    }

    // TODO-CASE Changes of the JVM state and annotations are found and reads are not.
    @Test
    void annotationsClassLiteralsAndStateChangesAreFound() throws IOException {
        String text = """
                @Isolated("why")
                @org.junit.jupiter.api.parallel.ResourceLock("system properties")
                // @Isolated
                @IsolatedSomething
                @ExtendWith(OutputCaptureExtension.class)
                class Sample {
                    void changes() {
                        System.setProperty("a", "b");
                        root.addAppender(appender);
                        System.getProperty("a");
                    }
                }
                """;

        assertThat(found("(?:.*\\.)?System\\.setProperty|.*\\.addAppender|(?:.*\\.)?OutputCaptureExtension\\.class", text))
                .containsExactly("5: OutputCaptureExtension.class", "8: System.setProperty", "9: root.addAppender");
        assertThat(found("@(?:.*\\.)?(?:Isolated|ResourceLock)", text)).containsExactly("1: @Isolated",
                "2: @org.junit.jupiter.api.parallel.ResourceLock");
    }

    // TODO-CASE A call on the result of a call is named with the parentheses of the first call.
    @Test
    void aCallOnTheResultOfACallIsFound() throws IOException {
        assertThat(found("(?:.*\\.)?environment\\(\\)\\.(?:put|putAll|remove)", """
                class Sample {
                    void plain() {
                        builder.environment().put("A", "1");
                        /* why */ builder.environment()
                                .putAll(env);
                        List.of("X").forEach(builder.environment()::remove);
                    }
                    /** {@code builder.environment().put} */
                    void shared() {
                        Shared.put(builder.environment(), "A", "1");
                        builder.environment().get("A");
                        String code = "builder.environment().put(\\"A\\", x)"; // builder.environment().remove("A")
                    }
                }
                """)).containsExactly("3: builder.environment().put", "4: builder.environment().putAll",
                "6: builder.environment().remove");
    }

    // TODO-CASE An instance is found when made or referred to by its constructor, and not when only named.
    @Test
    void newInstancesAreFound() throws IOException {
        assertThat(found("new (?:.*\\.)?ClassFileImporter", """
                class Sample {
                    JavaClasses c = new ClassFileImporter().importPackages("x");
                    Supplier<ClassFileImporter> made = ClassFileImporter::new;
                    JavaClasses d = ArchitectureRules.productionClasses("x");
                    JavaClasses e = ArchitectureRules.classesOf(A.class);
                }
                """)).containsExactly("2: new ClassFileImporter", "3: new ClassFileImporter");
    }

    // TODO-CASE A search without a file fails instead of answering nothing.
    @Test
    void aSearchWithoutAFileFails() {
        assertThatThrownBy(() -> CodeUses.in(List.of(), Pattern.compile("x"))).isInstanceOf(IllegalArgumentException.class);
    }
}
