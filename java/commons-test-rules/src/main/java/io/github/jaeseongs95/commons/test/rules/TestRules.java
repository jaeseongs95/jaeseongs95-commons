// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Rules of the sources of tests, so that no test starts from what another one left: a test that changes state of the whole JVM
 * says so, no test says in which order tests run, and no static field of a test changes.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TestRules {

    /** A change of state that the whole JVM shares. */
    private static final Pattern JVM_STATE = Pattern.compile(
            "(?:.*\\.)?System\\.(?:setProperty|clearProperty|setProperties|setOut|setErr|setIn)"
                    + "|(?:.*\\.)?(?:TimeZone|Locale)\\.setDefault"
                    + "|(?:.*\\.)?Security\\.(?:addProvider|insertProviderAt|removeProvider|setProperty)"
                    + "|.*\\.(?:addAppender|detachAppender|detachAndStopAllAppenders|setLevel)"
                    + "|(?:.*\\.)?DriverManager\\.(?:registerDriver|deregisterDriver|setLoginTimeout|setLogWriter)"
                    + "|(?:.*\\.)?Thread\\.setDefaultUncaughtExceptionHandler"
                    + "|(?:.*\\.)?(?:ProxySelector|CookieHandler|Authenticator|ResponseCache|HttpsURLConnection)\\.setDefault\\w*"
                    + "|(?:.*\\.)?setURLStreamHandlerFactory|(?:.*\\.)?OutputCaptureExtension\\.class");
    /** The declaration of a test that changes state of the JVM. */
    private static final Pattern DECLARED = Pattern.compile("@(?:.*\\.)?(?:Isolated|ResourceLock)");
    /** A way to say in which order tests run; the {@code @Order} of Spring, which orders beans, is another one. */
    private static final Pattern TEST_ORDER = Pattern.compile(
            "org\\.junit\\.jupiter\\.api\\.(?:\\*|Order\\b|TestMethodOrder|TestClassOrder|MethodOrderer|ClassOrderer)");
    /** A static field that is not final, with the annotations before it. */
    private static final Pattern CHANGING_STATIC = Pattern.compile("(?m)^[ \\t]*((?:@[\\w.]+(?:\\([^)\\n]*\\))?\\s+)*)"
            + "(?:(?:private|protected|public)[ \\t]+)?static[ \\t]+(?:volatile[ \\t]+)?"
            + "(?!(?:final|class|record|enum|interface|void|abstract|synchronized)\\b)"
            + "[\\w.]+(?:<[^()=;{]*>)?(?:\\[\\])*[ \\t]+\\w+[ \\t]*(?:=[^=;][^;]*)?;");

    /**
     * A test source that changes state of the whole JVM (system properties, default time zone or locale, standard streams,
     * security providers, appenders or levels of a logger, drivers, default handlers) declares {@code @Isolated} or
     * {@code @ResourceLock}, because the classes of a module may run at the same time in one JVM.
     *
     * @param roots   folders or single files of test sources
     * @param allowed files that may change the state without declaring it, as they are found under the roots
     * @return one text per file, which begins with the file and names each change with its line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> undeclaredJvmState(List<Path> roots, Set<Path> allowed) {
        List<Path> files = SourceFiles.required(SourceFiles.under(roots, ".java"), roots);
        List<String> problems = new ArrayList<>();
        Map<Path, List<CodeUses.Use>> changes = CodeUses.in(files, JVM_STATE);
        Set<Path> declaring = changes.isEmpty() ? Set.of()
                : CodeUses.in(List.copyOf(changes.keySet()), DECLARED).keySet();
        changes.forEach((file, uses) -> {
            if (!declaring.contains(file) && !allowed.contains(file)) {
                problems.add(file + ": " + uses);
            }
        });
        return problems;
    }

    /**
     * No test source says in which order tests or test classes run, and no static field of a test changes but the ones that
     * JUnit fills ({@code @TempDir}, {@code @RegisterExtension}). Comments and literals are not read. A file that has to break
     * the rule, such as a sample of another rule, is filtered from the answer by the caller.
     *
     * @param roots folders or single files of test sources
     * @return one text per place, which begins with the file and the line
     * @throws IllegalArgumentException when the roots hold no Java file
     */
    public static List<String> orderedTests(List<Path> roots) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(SourceFiles.under(roots, ".java"), roots)) {
            String code = CodingScan.blank(SourceFiles.read(file), true);
            TEST_ORDER.matcher(code).results()
                    .forEach(found -> problems.add(file + ":" + SourceFiles.lineOf(code, found.start()) + ": " + found.group()));
            CHANGING_STATIC.matcher(code).results()
                    .filter(found -> !found.group(1).contains("@TempDir") && !found.group(1).contains("@RegisterExtension"))
                    .forEach(found -> problems.add(file + ":" + SourceFiles.lineOf(code, found.end() - 1) + ": "
                            + found.group().strip().replaceAll("\\s+", " ")));
        }
        return problems;
    }
}
