// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The checks of scripts against handlers, tables and requests. */
@VeridgerKind("UNIT")
class ScriptSourceTest {

    private static final Map<String, String> REPLACED = Map.of("pending", "request", "pendingTrigger", "trigger");
    private static final Pattern ASKING = Pattern.compile(
            "(?:(?<![\\w$])action:|(?<![\\w$])ask\\(\\s*\"\\w+\",|<TypedConfirm\\s+action=)\\s*$");
    private static final Pattern PAGE_FORM = Pattern.compile("(?<![\\w$])usePageForm\\(\\s*$");

    // TODO-CASE a handler that does not log or throw on every way is a swallowed failure, whatever surrounds it
    @ParameterizedTest
    @ValueSource(strings = {
            "try { a(); } catch (e) {" + "}",
            "try { a(); } catch (e) { /* console.error(e) */ }",
            "try { a(); } catch (e) {\n  // throw e;\n  show();\n}",
            "try { a(); } catch { console.error('failed'); }",
            "try { a(); } catch (e) { if (e) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e.stale) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e instanceof Error) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e.name === 'AbortError') { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (busy) { console.error('failed', e); } }",
            "try { a(); } catch (e) { show('throw away'); }",
            "try { a(); } catch (e) { return; console.error('failed', e); }",
            "try { a(); } catch (e) { console.error('failed e'); }",
            "try { a(); } catch (e) { console.error(`failed e`); }",
            "try { a(); } catch (e) { console.error('failed', o.e); }",
            "try { a(); } catch ({ message }) { console.error('failed', message); }",
            "const r = /a\\/\\/b/; try { a(); } catch (e) {" + "}",
            "const open = '/*'; try { a(); } catch (e) {" + "} const close = '*/';",
            "const text = `${b(`}`)}`; try { a(); } catch (e) { show(e); }",
            "load().catch(() => null);",
            "load().catch(e => null);",
            "load().catch((e) => { show(e); });",
            "try { a(); } catch (e) { if (e.aborted) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (window.aborted) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (x.aborted && y) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e instanceof Object) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e instanceof DOMException) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (alwaysRefused(e)) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (stale()) { return; } console.error('failed', e); }",
            "const stale = () => true; try { a(); } catch (e) { if (stale()) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (x !== request) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { do { return; } while (0); console.error('failed', e); }",
            "if (a) /\"/.test(b); try { c(); } catch (e) {" + "}"})
    void aSwallowedFailureIsFound(String script) {
        assertThat(new ScriptSource(script, REPLACED).silentCatches()).hasSize(1);
    }

    // TODO-CASE a handler that tells the failure on every way, or names the failure it expects, passes
    @ParameterizedTest
    @ValueSource(strings = {
            "try { a(); } catch (e) { console.error('failed', e); }",
            "try { a(); } catch (e) { const brace = '}'; console.error('failed', e); }",
            "try { a(); } catch (e) { console.warn(`failed ${b}`, e); show(); }",
            "try { a(); } catch (e) { if (b) { console.error('one', e); } else { throw e; } }",
            "try { a(); } catch (e) { if (e instanceof URIError) { return b; } throw e; }",
            "try { a(); } catch (e) { if (!(e instanceof SyntaxError)) { throw e; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (call.signal.aborted && e?.name === 'AbortError') { return; } console.error('failed', e); }",
            "load().catch((e) => console.error('failed', e));",
            "load().catch(e => { throw e; });",
            "const word = 'catch (e) {" + "}';",
            "function refused(x) { return x instanceof DOMException && (x.name === 'SecurityError' || x.name === 'DataError'); } "
                    + "try { a(); } catch (e) { if (!refused(e)) { console.error('failed', e); } }",
            "const stale = () => signal.aborted || pendingTrigger !== trigger || (details && !dialog.open); "
                    + "try { a(); } catch (e) { if (stale()) { return; } console.error('failed', e); }",
            "try { a(); } catch (e) { if (e instanceof DOMException && e.name === 'SecurityError') { return; } throw e; }",
            "try { a(); } catch (e) { if (pending !== request || request.controller.signal.aborted) { return; } throw e; }",
            "if (a) /\"/.test(b); try { c(); } catch (e) { console.error('failed', e); }"})
    void aToldFailureIsAccepted(String script) {
        assertThat(new ScriptSource(script, REPLACED).silentCatches()).isEmpty();
    }

    // TODO-CASE a request that destroys something without asking is found
    @ParameterizedTest
    @ValueSource(strings = {
            "router.post(\"/keys/retire\")",
            "form.post('/keys/delete')",
            "router.delete(`/keys/${id}/remove`)",
            "<form action=\"/keys/destroy\">",
            "const form = usePageForm(\"/keys/revoke\", {});",
            "fetch(\"/keys/prune\", { method: \"POST\" })"})
    void aRequestThatDoesNotAskIsFound(String source) {
        assertThat(unasked(source)).hasSize(1);
    }

    // TODO-CASE a request that asks first passes, and an address in a comment is no request
    @ParameterizedTest
    @ValueSource(strings = {
            "usePageForm(\"/keys\", {})",
            "confirm.ask({ action: \"/keys/retire\" })",
            "ask(\"clear\", \"/keys/clear\")",
            "<TypedConfirm action=\"/keys/revoke\" />",
            "const form = usePageForm(\"/keys/delete\", {}); return <Dialog open />;",
            "// router.post(\"/keys/retire\")\n/* \"/keys/delete\" */"})
    void aRequestThatAsksIsAccepted(String source) {
        assertThat(unasked(source)).isEmpty();
    }

    // TODO-CASE only a later request that is named as replaced ends a handler early
    @Test
    void aReplacedRequestIsNamedByTheCaller() {
        String script = "try { a(); } catch (e) { if (latest !== mine) { return; } console.error('failed', e); }";

        assertThat(new ScriptSource(script).silentCatches()).hasSize(1);
        assertThat(new ScriptSource(script, Map.of("latest", "mine")).silentCatches()).isEmpty();
    }

    // TODO-CASE the text without comments keeps its strings and its length, and every catch word of the code is counted once
    @Test
    void commentsAreBlankedAndCatchesCounted() {
        String script = "load('a//b'); /* catch */ p.catch(f); try { g(); } catch (e) { say('catch'); }";
        ScriptSource read = new ScriptSource(script);

        assertThat(read.withoutComments()).isEqualTo(script.replace("/* catch */", " ".repeat("/* catch */".length())));
        assertThat(read.catches()).isEqualTo(2);
    }

    // TODO-CASE the handlers of a source with markup are read one by one
    @Test
    void handlersOfMarkupAreReadAlone() {
        String screen = """
                const a = <div>{'x'}</div>;
                // catch (e) { }
                try { save(); } catch (e) { console.error('failed', e); }
                load().catch(() => null);
                return <p href="https://example.org">text</p>;
                """;

        ScriptSource.MarkupCatches read = ScriptSource.silentCatchesOfMarkup(screen, Map.of());

        assertThat(read.handlers()).isEqualTo(2);
        assertThat(read.silent()).singleElement().asString().contains("catch(() => null)");
        assertThat(ScriptSource.silentCatchesOfMarkup("const a = <p>text</p>;", Map.of()).handlers()).isZero();
        assertThatThrownBy(() -> ScriptSource.silentCatchesOfMarkup("try { a(); } catch (e) {", Map.of()))
                .isInstanceOf(IllegalStateException.class);
    }

    // TODO-CASE a table without a caption is found
    @Test
    void aTableWithoutACaptionIsFound() {
        String screen = """
                <table className="named">
                  <caption>Keys</caption>
                </table>
                <table className="unnamed">
                  <tbody />
                </table>
                {/* <table></table> */}
                """;

        assertThat(ScriptSource.tablesWithoutCaption(screen)).containsExactly("<table className=\"unnamed\">");
    }

    private static List<String> unasked(String source) {
        return ScriptSource.unconfirmedRequests(source, (before, whole) -> ASKING.matcher(before).find()
                || PAGE_FORM.matcher(before).find() && whole.contains("<Dialog"));
    }

    // TODO-CASE the comments of a script that holds markup are taken out and the address of a link is kept
    @Test
    void commentsOfMarkupAreTakenOut() {
        String source = """
                <a href="https://example.org">x</a> // fetch("/a")
                {/* <input name="b" />
                 */}
                const path = /\\//;
                """;

        assertThat(ScriptSource.withoutMarkupComments(source))
                .isEqualTo("<a href=\"https://example.org\">x</a>  \n{ }\nconst path = /\\//;\n");
    }
}
