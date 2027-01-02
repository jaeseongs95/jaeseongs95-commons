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
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule that no source runs a text as code, on samples of each language. */
@VeridgerKind("UNIT")
class DynamicCodeRulesTest {

    // TODO-CASE every way to run a text as code is found in each language and look-alikes are not
    @Test
    void theRuleFindsEveryForm(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("Page.java"), """
                class Page {
                    String list = "<script>document.write(window.t.html());</script>";
                    String run = "eval (text)";
                    String made = "new Function('a', text)";
                    String later = "setTimeout('go()', 10)";
                    String fine = "setTimeout(() => go(), 10); pattern.exec(text); window.evaluate(text)";
                    Object engine = new ScriptEngineManager();
                    Object shell = new GroovyShell();
                    Object spel = new SpelExpressionParser();
                    Object also = Function.identity();
                }
                """);
        Files.writeString(folder.resolve("page.mjs"), "document . writeln(x);\n");
        Files.writeString(folder.resolve("run.js"), """
                execSync('npm ci');
                spawnSync(node, args, { shell: true });
                spawnSync(node, args, { shell: false });
                """);
        Files.writeString(folder.resolve("tool.py"), """
                value = ast.literal_eval(node)
                exec(text)
                result = eval(text)
                code = compile(text, "f", "exec")
                run = getattr(builtins, "eval")
                builtins.exec(text)
                compiled = re.compile(text)
                """);
        Files.writeString(folder.resolve("vm.cjs"), """
                (0, eval)("1+1");
                globalThis.eval(text);
                globalThis["eval"](text);
                Function("return 1")();
                const made = new AsyncFunction(text);
                vm.runInNewContext(text);
                new vm.Script(text);
                child_process.exec(text);
                require('node:child_process').exec(text);
                const { runInThisContext } = require('node:vm');
                exec(text);
                const compiled = pattern.exec(text); window.evaluate(text); const isAsyncFunction = evaluate;
                """);
        Files.writeString(folder.resolve("work.ps1"), "Invoke-Expression $x\niex $x\n[scriptblock]::Create($x)\n");
        Files.writeString(folder.resolve("work.sh"), """
                eval "$cmd"
                if x; then eval "$y"; fi
                node --eval x
                # evaluate the result
                """);
        Files.writeString(folder.resolve("yaml.yml"), "  run: eval \"$X\"\n  - name: evaluate\n");
        Files.writeString(folder.resolve("zz.gradle"), "Eval.me(x)\n");
        Files.createDirectories(folder.resolve("node_modules/lib"));
        Files.writeString(folder.resolve("node_modules/lib/index.js"), "eval(text);\n");

        assertThat(DynamicCodeRules.problems(folder, Set.of())).containsExactly(
                "Page.java:2: String list = \"<script>document.write(window.t.html());</script>\";",
                "Page.java:3: String run = \"eval (text)\";",
                "Page.java:4: String made = \"new Function('a', text)\";",
                "Page.java:5: String later = \"setTimeout('go()', 10)\";",
                "Page.java:7: Object engine = new ScriptEngineManager();",
                "Page.java:8: Object shell = new GroovyShell();",
                "Page.java:9: Object spel = new SpelExpressionParser();",
                "page.mjs:1: document . writeln(x);",
                "run.js:1: execSync('npm ci');",
                "run.js:2: spawnSync(node, args, { shell: true });",
                "tool.py:2: exec(text)",
                "tool.py:3: result = eval(text)",
                "tool.py:4: code = compile(text, \"f\", \"exec\")",
                "tool.py:5: run = getattr(builtins, \"eval\")",
                "tool.py:6: builtins.exec(text)",
                "vm.cjs:1: (0, eval)(\"1+1\");",
                "vm.cjs:2: globalThis.eval(text);",
                "vm.cjs:3: globalThis[\"eval\"](text);",
                "vm.cjs:4: Function(\"return 1\")();",
                "vm.cjs:5: const made = new AsyncFunction(text);",
                "vm.cjs:6: vm.runInNewContext(text);",
                "vm.cjs:7: new vm.Script(text);",
                "vm.cjs:8: child_process.exec(text);",
                "vm.cjs:9: require('node:child_process').exec(text);",
                "vm.cjs:10: const { runInThisContext } = require('node:vm');",
                "vm.cjs:11: exec(text);",
                "work.ps1:1: Invoke-Expression $x",
                "work.ps1:2: iex $x",
                "work.ps1:3: [scriptblock]::Create($x)",
                "work.sh:1: eval \"$cmd\"",
                "work.sh:2: if x; then eval \"$y\"; fi",
                "yaml.yml:1: run: eval \"$X\"",
                "zz.gradle:1: Eval.me(x)");
    }

    // TODO-CASE scripts of every extension of JavaScript and TypeScript are read
    @Test
    void theRuleReadsEveryKindOfScript(@TempDir Path folder) throws IOException {
        List<String> extensions = List.of("cjs", "cts", "js", "jsx", "mjs", "mts", "ts", "tsx");
        for (String extension : extensions) {
            Files.writeString(folder.resolve("run." + extension), "eval(text);\n");
        }

        assertThat(DynamicCodeRules.problems(folder, Set.of())).containsExactlyElementsOf(
                extensions.stream().map(extension -> "run." + extension + ":1: eval(text);").toList());
    }

    // TODO-CASE the ways around the names are found and harmless code is not
    @Test
    void theRuleFindsTheWaysAround(@TempDir Path folder) throws IOException {
        List<String> around = List.of(
                "globalThis['ev' + 'al'](text);",
                "globalThis['Function'](text)();",
                "eval?.(text);",
                "Reflect.construct(Function, [text]);",
                "Reflect.apply(eval, null, [text]);",
                "(() => {}).constructor(text)();",
                "await import('node:vm');",
                "document['write'](text);",
                "const made = document.createElement('script');",
                "window?.[name](text);",
                "const run = eval;",
                "[].filter['constructor'](text)();",
                "queue.map(Function);",
                "await import(`data:text/javascript,${text}`);",
                "const { eval: run } = globalThis;",
                "const { Function: Made, JSON } = window;",
                "const { constructor: Made } = value;",
                "const C = (() => {}).constructor;",
                "const D = Function.prototype.constructor;",
                "const E = handler.constructor;",
                "const F = value?.constructor;",
                "const G = value?.inner.constructor;",
                "const { constructor } = fn;",
                "let { name, constructor, } = fn;",
                "({ constructor } = fn);",
                "Reflect.get(globalThis, 'ev' + 'al')(text);",
                "setTimeout?.('go()', 0);");
        Files.write(folder.resolve("around.mjs"), around);
        List<String> python = List.of(
                "__import__('builtins').__dict__['eval'](text)",
                "importlib.import_module(\"builtins\")",
                "table['exec'](text)",
                "getattr(builtins, 'ev' + 'al')(text)");
        Files.write(folder.resolve("around.py"), python);
        List<String> java = List.of(
                "Object a = Ognl.getValue(text, root);",
                "Object b = MVEL.eval(text);",
                "Object c = new JexlEngine();");
        Files.write(folder.resolve("Around.java"), java);
        Files.writeString(folder.resolve("fine.ts"), """
                delete globalThis[name];
                const size = window[0];
                const data = document.createElement("script");
                data.type = "application/json";
                const box = document.createElement("div");
                const kinds = ["write", "eval"];
                class A { constructor(x) {} }
                const { name } = value?.constructor.prototype;
                const made = value?.constructor === Object;
                await import("./page.js");
                Reflect.apply(veridgerCase, null, []);
                document.body.append(box);
                if (value.constructor === Object) { keep(value); }
                const label = make().constructor.name;
                Child.prototype.constructor = Child;
                setTimeout?.(() => go(), 0);
                Reflect.get(window, "setTimeout");
                """);
        Files.writeString(folder.resolve("fine.py"), "names = frozenset({\"eval\", \"exec\"})\n");
        // no extension, so no script, whatever the name says
        Files.writeString(folder.resolve("js"), "eval(text);\n");

        assertThat(DynamicCodeRules.problems(folder, Set.of())).containsExactlyInAnyOrderElementsOf(Stream.of(
                        numbered("around.mjs", around), numbered("around.py", python), numbered("Around.java", java))
                .flatMap(List::stream).toList());
    }

    // TODO-CASE a call split over lines and a script element are found
    @Test
    void theRuleReadsAFileAsOneText(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("split.mjs"), """
                eval
                (text);
                const made = document.createElement(
                'script'
                );
                const box = document.createElement("script");
                box.type = "application/json"; box.type = "text/javascript"; box.text = text;
                const data = document.createElement("script");
                data.type = 'application/ld+json'; // read by search engines
                """);
        Files.writeString(folder.resolve("split.py"), "result = eval\n(text)\n");
        Files.writeString(folder.resolve("steps.yaml"), """
                - run: python3 -c "eval(input())"
                - run: node -e "new Function(process.argv[1])()"
                - run: |

                    eval "$X"
                """);

        assertThat(DynamicCodeRules.problems(folder, Set.of())).containsExactlyInAnyOrder(
                "split.mjs:1: eval",
                "split.mjs:3: const made = document.createElement(",
                "split.mjs:6: const box = document.createElement(\"script\");",
                "split.py:1: result = eval",
                "steps.yaml:1: - run: python3 -c \"eval(input())\"",
                "steps.yaml:2: - run: node -e \"new Function(process.argv[1])()\"",
                "steps.yaml:5: eval \"$X\"");
    }

    // TODO-CASE an empty folder and a missing excluded file fail
    @Test
    void anEmptyFolderFails(@TempDir Path folder) {
        assertThatThrownBy(() -> DynamicCodeRules.problems(folder, Set.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DynamicCodeRules.problems(folder, Set.of("no.js")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> numbered(String file, List<String> lines) {
        return IntStream.range(0, lines.size()).mapToObj(no -> file + ":" + (no + 1) + ": " + lines.get(no)).toList();
    }
}
