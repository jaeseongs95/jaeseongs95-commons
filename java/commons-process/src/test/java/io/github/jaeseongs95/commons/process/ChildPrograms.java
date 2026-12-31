// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import io.github.jaeseongs95.commons.test.Awaiting;

/**
 * The small Java programs the process tests run, and the waits for what they do. The programs are compiled once per JVM (the JDK's own compiler, in this JVM), their class files are
 * copied into the folder they run in, and they are started as {@code java -cp . Name}, so nothing depends on any program but the test JVM's own {@code java}.
 */
final class ChildPrograms {
    static final String JAVA = ProcessHandle.current().info().command().orElseThrow();
    /** The heap of every JVM these tests start themselves. */
    static final String JAVA_HEAP = "-Xmx128m";
    private static final Duration DEADLINE = Duration.ofSeconds(120);
    /** The compiled programs of this JVM: the folder of each class name and source that was compiled. */
    private static final Map<String, Path> COMPILED = new ConcurrentHashMap<>();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(ChildPrograms::deleteCompiled, "child-programs-cleanup"));
    }

    private ChildPrograms() {
    }

    /** Puts the program {@code source} (the class {@code className}) into {@code folder}: its source and its class files. */
    static void program(Path folder, String className, String source) throws IOException {
        Files.writeString(folder.resolve(className + ".java"), source);
        Path compiled = COMPILED.computeIfAbsent(className + "\u0000" + source, _ -> compile(className, source));
        try (Stream<Path> classes = Files.list(compiled)) {
            for (Path file : classes.filter(path -> path.getFileName().toString().endsWith(".class")).toList()) {
                Files.copy(file, folder.resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static Path compile(String className, String source) {
        try {
            Path folder = Files.createTempDirectory("child-program-");
            Path file = folder.resolve(className + ".java");
            Files.writeString(file, source);
            JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            if (compiler == null) {
                throw new IllegalStateException("The test JVM has no Java compiler");
            }
            int result = compiler.run(null, null, null, "-d", folder.toString(), file.toString());
            if (result != 0) {
                throw new IllegalStateException("The program " + className + " did not compile");
            }
            return folder;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteCompiled() {
        for (Path folder : COMPILED.values()) {
            try (Stream<Path> walk = Files.walk(folder)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // Best-effort shutdown cleanup.
                    }
                });
            } catch (IOException ignored) {
                // Best-effort shutdown cleanup.
            }
        }
    }

    static void awaitFile(Path file) throws InterruptedException {
        awaitCondition(() -> Files.exists(file), "the file " + file);
    }

    /** The process id a file will hold: waits until the file has a whole number in it (a file can be seen before its text is written). */
    static long awaitPid(Path file) throws InterruptedException, IOException {
        awaitCondition(() -> {
            try {
                return Files.exists(file) && Files.readString(file).matches("\\d+");
            } catch (IOException notYet) {
                return false;
            }
        }, "the process id in " + file);
        return Long.parseLong(Files.readString(file));
    }

    /** Waits until {@code condition} holds: what the tests wait for is done by another process, so the condition is asked again until the deadline. */
    static void awaitCondition(BooleanSupplier condition, String what) throws InterruptedException {
        Awaiting.until(condition::getAsBoolean, DEADLINE, what);
    }
}
