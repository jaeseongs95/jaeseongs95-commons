// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * No source runs text as code, also not by a way around the names that do it: a page that writes markup into itself while it is
 * parsed, a script that evaluates a text (also indirectly), a function made of a text, a timer given a text, the {@code vm}
 * module of Node, a Node script that has a shell read a command line, an evaluator of the JVM (a script engine, Groovy or SpEL),
 * a Python script that compiles, evaluates or executes one, and a shell, PowerShell or workflow script that runs a text. Such
 * text is outside every review of the code it becomes. A file is read as one text, so that what is split over lines is found.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DynamicCodeRules {

    /** Folders that hold no source: what builds, tools and package managers write, and shipped third-party code. */
    private static final Set<String> NOT_SOURCES = Set.of(".git", ".gradle", ".idea", "build", "out", "node_modules", "vendor",
            ".venv", "venv", "__pycache__", ".pytest_cache", "dist", "target", "bin");
    /**
     * Code of a page or of Node, also as a text in a Java test that a browser runs. Beside the names themselves it finds the
     * ways around them: a property of the global object or of the document that brackets pick, whose name can be put together
     * while the code runs; a dangerous name between brackets on any object; the function that makes functions reached through
     * the constructor of any value, called or kept for a later call; and {@code eval} or {@code Function} handed on as a value,
     * also taken out of the global object by its name. A dot reaches every property
     * that a script names on purpose, so brackets on the two objects are left only to a number and to deleting.
     */
    private static final String SCRIPT = "\\bdocument\\s*\\??\\.\\s*write(?:ln)?\\s*(?:\\?\\.)?\\s*\\(|(?<![.\\w])eval\\s*(?:\\?\\.)?\\s*\\(|,\\s*eval\\s*\\)"
            + "|\\b(?:globalThis|window|self|global)\\s*\\??\\.\\s*(?:eval|Function)\\b"
            + "|(?<!delete )\\b(?:globalThis|window|self|global|document)\\s*(?:\\?\\.)?\\s*\\[(?!\\s*\\d)"
            + "|[\\w$\\])}]\\s*(?:\\?\\.)?\\s*\\[\\s*[\"'`](?:eval|Function|constructor|write|writeln)[\"'`]\\s*]"
            + "|(?<![.\\w$])Function\\s*(?:\\?\\.)?\\s*\\(|\\b(?:Async|Generator|AsyncGenerator)Function\\b"
            + "|\\.\\s*constructor\\s*(?:\\?\\.\\s*)?(?:\\(|\\.\\s*(?:call|apply|bind)\\s*\\()"
            + "|[)\\]}]\\s*\\.\\s*constructor\\b(?!\\s*(?:\\.\\s*[\\w$]|[=!]=))"
            + "|\\bFunction\\s*(?:\\.\\s*prototype\\s*)?\\.\\s*constructor\\b"
            + "|(?<![=!<>])=\\s*[\\w$]+(?:\\??\\.[\\w$]+)*\\??\\.constructor[ \\t]*(?=[;,)]|$)"
            // taken out of any value by its own name
            + "|(?:\\b(?:const|let|var)\\s*|\\(\\s*)\\{(?:[^{}=]*,)?\\s*constructor\\s*(?:,[^{}=]*)?}\\s*=(?!=)"
            + "|\\bconstructor\\s*:\\s*[\\w$]+\\s*(?:,[^{}=]*)?}\\s*=(?!=)"
            + "|(?<![.\\w$])(?:eval|Function)\\s*(?::\\s*[\\w$]+\\s*)?(?:,[^{}=]*)?}\\s*=\\s*(?:globalThis|window|self|global)\\b"
            + "|\\bReflect\\s*\\.\\s*(?:apply|construct)\\s*\\(\\s*(?:eval|Function)\\b"
            // unless the name is written out, and is not one that runs a text
            + "|\\bReflect\\s*\\.\\s*get\\s*\\(\\s*(?:globalThis|window|self|global|document)\\b"
            + "(?!\\s*,\\s*[\"'](?!(?:eval|Function)[\"'])\\w+[\"']\\s*[,)])"
            + "|[(,=\\[?:]\\s*eval\\s*(?=[,)\\];?:]|$)"
            + "|\\bset(?:Timeout|Interval)\\s*(?:\\?\\.)?\\s*\\(\\s*[\"'`]"
            + "|\\bvm\\s*\\.\\s*(?:runInContext|runInNewContext|runInThisContext|compileFunction|Script|SourceTextModule)\\b"
            + "|\\b(?:require\\s*\\(\\s*|from\\s+|import\\s*\\(\\s*)[\"'`](?:node:)?vm[\"'`]"
            // a module whose source is the address itself
            + "|\\bimport\\s*\\(\\s*[\"'`](?:data|blob):"
            // a command line that a shell reads: child_process runs a program with its arguments instead
            + "|\\bexecSync\\s*\\(|\\bshell\\s*:\\s*true\\b"
            + "|(?:\\bchild_process\\b[\"'`]?(?:\\s*\\))?|\\b(?:childProcess|cp))\\s*\\.\\s*exec\\s*\\(";
    /** {@code Function} handed on as a value; in Java the same words are the cast to the interface of that name. */
    private static final String FUNCTION_AS_A_VALUE = "[(,=\\[?:]\\s*Function\\s*(?=[,)\\];?:]|$)";
    /**
     * A script element that code makes. The pattern starts with the name of the method, so that it is looked for as a text and
     * never tried at every place of a line; the name that the element is kept under is read back from there by
     * {@link #keptUnder}.
     */
    private static final Pattern SCRIPT_ELEMENT = Pattern.compile(
            "(?<!\\w)createElement(?:NS)?\\s*+\\((?:[^)\"'`]++|[\"'`](?!script[\"'`])[^\"'`]*+[\"'`])*+[\"'`]script[\"'`]");
    /** The evaluators of the JVM. */
    private static final String JVM = "\\b(?:ScriptEngineManager|GroovyShell|GroovyClassLoader|GroovyScriptEngine"
            + "|SpelExpressionParser|Ognl|OgnlContext|MVEL|JexlEngine|JexlBuilder)\\b|\\bEval\\s*\\.\\s*(?:me|x|xy|xyz)\\s*\\(";
    /**
     * The built-ins of Python that run a text; a method of the same name, such as {@code re.compile}, is another thing. They are
     * found by their names, also picked out of a mapping or out of the module of the built-ins that is imported for it.
     */
    private static final String PYTHON = "(?<![.\\w])(?:eval|exec|compile)\\s*\\("
            + "|\\b(?:builtins|__builtins__)\\s*\\.\\s*(?:eval|exec|compile)\\b"
            + "|\\bgetattr\\s*\\([^)]*,\\s*[\"'](?:eval|exec|compile)[\"']"
            // any name picked out of the built-ins by a text, which can be put together while the code runs
            + "|\\bgetattr\\s*\\(\\s*(?:builtins|__builtins__)\\b"
            + "|\\[\\s*[\"'](?:eval|exec|compile)[\"']\\s*]"
            + "|\\b(?:__import__|import_module)\\s*\\(\\s*[\"']builtins[\"']";
    /** The command {@code eval} where a shell reads a command: at the start of a line or behind what ends one. */
    private static final String SHELL = "(?:^|[;&|({`]|\\b(?:then|do|else|run:))[ \\t]*(?:(?:builtin|command)[ \\t]+)?eval(?=[ \\t])";
    private static final String POWERSHELL = "(?i:\\bInvoke-Expression\\b|(?<![\\w.$-])iex(?![\\w.-])"
            + "|\\[scriptblock]\\s*::\\s*Create\\b)";

    private static final Pattern IN_JAVA = lineAware(SCRIPT + "|" + JVM);
    private static final Pattern IN_PAGE = lineAware(SCRIPT + "|" + FUNCTION_AS_A_VALUE);
    /** In a script of Node a bare {@code exec} is the one of child_process; {@code pattern.exec} is that of a RegExp. */
    private static final String NODE = SCRIPT + "|" + FUNCTION_AS_A_VALUE + "|(?<![.\\w$])exec\\s*\\(";
    private static final Pattern IN_NODE = lineAware(NODE);
    private static final Pattern IN_PYTHON = lineAware(PYTHON);
    private static final Pattern IN_GRADLE = lineAware(JVM);
    private static final Pattern IN_SHELL = lineAware(SHELL);
    private static final Pattern IN_POWERSHELL = lineAware(POWERSHELL);
    /** A step of a workflow runs a shell, and a shell runs a script of Python or Node that the step itself holds. */
    private static final Pattern IN_WORKFLOW = lineAware(SHELL + "|" + POWERSHELL + "|" + PYTHON + "|" + NODE);

    /** A pattern that is looked for in a whole file, where {@code ^} and {@code $} still mean the ends of a line. */
    private static Pattern lineAware(String pattern) {
        return Pattern.compile(pattern, Pattern.MULTILINE);
    }

    /**
     * Reads every script, Java source, page and build script under the root, but the ones in the folders that hold no source and
     * the excluded ones, and returns the places that run a text as code. A file without an ending is no script, but one in a
     * {@code .githooks} folder is a shell script.
     *
     * @param root     the folder of the repository
     * @param excluded paths from the root with {@code /} of files that are not read, such as the samples of this rule
     * @return the places, as {@code path:line: text of the line}
     * @throws IllegalArgumentException when no such file is found, or an excluded file does not exist
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static List<String> problems(Path root, Set<String> excluded) {
        excluded.forEach(path -> {
            if (!Files.isRegularFile(root.resolve(path))) {
                throw new IllegalArgumentException("an excluded file does not exist: " + path);
            }
        });
        List<Path> files = SourceFiles.under(root, NOT_SOURCES).stream()
                .filter(file -> !excluded.contains(relative(root, file)) && patternOf(file).isPresent()).toList();
        List<String> found = new ArrayList<>();
        for (Path file : SourceFiles.required(files, root)) {
            found.addAll(placesIn(root, file));
        }
        return found;
    }

    /** The rule of a file by its name; a file that is no script has none. */
    private static Optional<Pattern> patternOf(Path file) {
        String name = file.getFileName().toString();
        Path parent = file.getParent();
        if (parent != null && parent.endsWith(".githooks")) {
            return Optional.of(IN_SHELL);
        }
        int dot = name.lastIndexOf('.');
        // a name without a dot has no extension: a file called "sh" or "js" is not a script for that
        return Optional.ofNullable(dot < 0 ? null : switch (name.substring(dot + 1)) {
            case "java" -> IN_JAVA;
            case "html" -> IN_PAGE;
            case "js", "mjs", "cjs", "jsx", "ts", "mts", "cts", "tsx" -> IN_NODE;
            case "py" -> IN_PYTHON;
            case "gradle", "kts", "groovy" -> IN_GRADLE;
            case "sh" -> IN_SHELL;
            case "ps1", "psm1", "cmd", "bat" -> IN_POWERSHELL;
            case "yml", "yaml" -> IN_WORKFLOW;
            default -> null;
        });
    }

    private static List<String> placesIn(Path root, Path file) {
        Pattern pattern = patternOf(file).orElseThrow();
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException(file.toString(), e);
        }
        String text = String.join("\n", lines);
        String path = relative(root, file);
        return IntStream.concat(pattern.matcher(text).results().mapToInt(MatchResult::start), scriptsMade(pattern, text))
                .map(at -> lineAt(text, at)).sorted().distinct()
                .mapToObj(no -> path + ":" + (no + 1) + ": " + lines.get(no).strip()).toList();
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    /** The number, from zero, of the line with the first character at or behind {@code at} that is no blank. */
    private static int lineAt(String text, int at) {
        int first = at;
        while (first < text.length() - 1 && Character.isWhitespace(text.charAt(first))) {
            first++;
        }
        return (int) text.substring(0, first).chars().filter(c -> c == '\n').count();
    }

    /** Where code of a page or of Node makes a script element that can run. */
    private static IntStream scriptsMade(Pattern pattern, String text) {
        if (pattern != IN_JAVA && pattern != IN_PAGE && pattern != IN_NODE) {
            return IntStream.empty();
        }
        return SCRIPT_ELEMENT.matcher(text).results().filter(element -> !carriesDataOnly(text, element))
                .mapToInt(MatchResult::start);
    }

    /** Whether the next line does nothing but set the type of the element to JSON: such an element only carries data. */
    private static boolean carriesDataOnly(String text, MatchResult element) {
        String name = keptUnder(text, element.start());
        int next = text.indexOf('\n', element.end()) + 1;
        if (name == null || next == 0) {
            return false;
        }
        int end = text.indexOf('\n', next);
        return text.substring(next, end < 0 ? text.length() : end)
                .matches("\\s*" + name + "\\.type\\s*=\\s*([\"'])application/(?:ld\\+)?json\\1\\s*;?\\s*(?://.*)?");
    }

    /**
     * The name that a value is kept under when the call at {@code at} is the right side of an assignment, as {@code name} in
     * {@code name = document.createElement(...)}, or null.
     */
    private static @Nullable String keptUnder(String text, int at) {
        int i = at;
        while (i > 0 && (isWordCharacter(text.charAt(i - 1)) || text.charAt(i - 1) == '.')) {
            i--;
        }
        i = beforeSpace(text, i);
        if (i == 0 || text.charAt(i - 1) != '=') {
            return null;
        }
        i = beforeSpace(text, i - 1);
        int end = i;
        while (i > 0 && isWordCharacter(text.charAt(i - 1))) {
            i--;
        }
        return i == end ? null : text.substring(i, end);
    }

    /** Where the space that ends before {@code at} begins; {@code at} itself when no space is there. */
    private static int beforeSpace(String text, int at) {
        int i = at;
        while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
            i--;
        }
        return i;
    }

    /** A character of a word as a pattern reads it: an ASCII letter or digit, or the underscore. */
    private static boolean isWordCharacter(char c) {
        return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
