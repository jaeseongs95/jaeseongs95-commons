// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.github.jaeseongs95.commons.test.browser.Browsers;
import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser.Device;
import io.github.jaeseongs95.commons.test.browser.TestBrowser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** Each check finds the defect that a page has planted and nothing on a page without it. */
@Tag("browser")
@VeridgerKind("INT")
class PageChecksTest {

    @TempDir
    static Path work;

    @RegisterExtension
    static final TestBrowser BROWSER = TestBrowser.ofPages(Browsers.SETTINGS, Browsers.PAGES, () -> work, 1280, 800);

    private static final String CLEAN = "<main><h1>Title</h1><p>Some words.</p><button>Go</button></main>";

    private final PageChecks checks = new PageChecks(Site.SETTINGS);

    /** Runs the test with a fresh page of 400 by 800 that shows the body. */
    private static void on(String body, PageTest test) throws Exception {
        try (Site site = new Site().page("/page", body); DevToolsBrowser browser = BROWSER.get().page(400, 800)) {
            browser.open(site.url("/page"), 400, 800, Device.DESKTOP);
            test.run(browser);
        }
    }

    private interface PageTest {
        void run(DevToolsBrowser browser) throws Exception;
    }

    // TODO-CASE A page without a defect passes every check of the layout.
    @Test
    void aCleanPagePasses() throws Exception {
        on(CLEAN, browser -> {
            assertThat(checks.layout(browser, 24, 13)).isEmpty();
            assertThat(checks.cutText(browser)).isEmpty();
            assertThat(checks.smallTargets(browser, 24)).isEmpty();
            assertThat(checks.wordsAndColumns(browser)).isEmpty();
            assertThat(checks.overlap(browser)).isEmpty();
            assertThat(checks.contrast(browser, "light")).isEmpty();
            assertThat(checks.largeText(browser)).isEmpty();
            assertThat(checks.insideWindow(browser, "main")).isEmpty();
            assertThat(checks.outOfCells(browser)).isEmpty();
            assertThat(checks.tabOrder(browser)).isEmpty();
            assertThat(checks.focusInSight(browser)).isEmpty();
            assertThat(PageExtent.problems(browser, 400, 2)).isEmpty();
        });
    }

    // TODO-CASE A page that scrolls sideways is told with every element that reaches past the window, in full.
    @Test
    void aPageThatScrollsSidewaysIsTold() throws Exception {
        String wide = IntStream.range(0, 5).mapToObj(i -> "<div id=\"wide" + i + "\" style=\"width:900px\">w</div>")
                .collect(Collectors.joining());
        on("<main>" + wide + "</main>", browser -> {
            assertThat(checks.layout(browser, 24, 13)).anySatisfy(found -> assertThat(found)
                    .startsWith("the page scrolls sideways by").contains("id=\"wide0\"", "id=\"wide4\""));
            assertThat(checks.largeText(browser)).anySatisfy(found -> assertThat(found).startsWith("the page scrolls sideways by"));
        });
    }

    // TODO-CASE A text that a box cuts off is told with the whole text.
    @Test
    void aCutTextIsToldInFull() throws Exception {
        String text = "unbroken".repeat(40) + "end";
        on("<main><div style=\"width:80px;overflow:hidden;white-space:nowrap\">" + text + "</div></main>",
                browser -> assertThat(checks.cutText(browser)).singleElement().asString().contains(text + "(over=", text + "</div>"));
    }

    // TODO-CASE A control below the least size is told, and a broken word and a row that is too high are told in full.
    @Test
    void smallTargetsAndBrokenWordsAreTold() throws Exception {
        on("<main><button style=\"width:10px;height:10px;min-width:0;min-height:0;padding:0\">x</button>"
                + "<div style=\"width:30px;word-break:break-all\">broken</div>"
                + "<table><thead><tr><th data-column=\"name\" style=\"text-align:left\"><span data-head>Name</span></th></tr></thead>"
                + "<tbody><tr><td style=\"height:200px\">" + "high row words ".repeat(6) + "end</td></tr></tbody></table></main>",
                browser -> {
                    assertThat(checks.smallTargets(browser, 24)).singleElement().asString().contains("<button", "10x10");
                    assertThat(checks.wordsAndColumns(browser)).hasSize(2)
                            .anyMatch(found -> found.startsWith("a word broken in the middle: broken"))
                            .anyMatch(found -> found.startsWith("a row of ") && found.endsWith("high row words end"));
                });
    }

    // TODO-CASE A pointer that does not tell what can be pressed, a field with small text and a cut placeholder are told.
    @Test
    void thePointerAndTheFieldsAreTold() throws Exception {
        on("<main><button style=\"cursor:default\">Go</button>"
                + "<input name=\"q\" placeholder=\"Search\" style=\"font-size:8px;min-height:48px\"></main>", browser -> assertThat(
                        checks.layout(browser, 24, 13)).hasSize(3)
                        .anyMatch(found -> found.startsWith("cursor default: <button"))
                        .anyMatch(found -> found.equals("small text in q: 8"))
                        .anyMatch(found -> found.equals("a placeholder that is cut in a letter: Search")));
    }

    // TODO-CASE With larger text, a list that scrolls without the button of its columns in sight is told.
    @Test
    void aListWithoutTheButtonOfItsColumnsIsTold() throws Exception {
        on("<main><div style=\"width:200px;overflow:auto\"><table><caption>Wide</caption><tbody><tr><td>"
                + "<div style=\"width:600px\">x</div></td></tr></tbody></table></div></main>", browser -> {
                    browser.textSize(32);
                    assertThat(checks.largeText(browser)).containsExactly("the button of the columns of Wide is out of sight");
                });
    }

    // TODO-CASE Every covered control is told, also when there are more than twenty.
    @Test
    void everyCoveredControlIsTold() throws Exception {
        String covered = IntStream.range(0, 25).mapToObj(i -> "<div style=\"position:relative\"><button>Covered " + i
                + "</button><span style=\"position:absolute;inset:0;background:#000\"></span></div>").collect(Collectors.joining());
        on("<main>" + covered + "</main>", browser -> assertThat(checks.overlap(browser))
                .anyMatch(found -> found.contains(">Covered 0</button>")).anyMatch(found -> found.contains(">Covered 24</button>")));
    }

    // TODO-CASE Every text with too little contrast is told with its whole text, also when there are more than twenty.
    @Test
    void everyFaintTextIsTold() throws Exception {
        String faint = IntStream.range(0, 25).mapToObj(i -> "<p style=\"color:#ccc\">faint words with a long end number " + i + "</p>")
                .collect(Collectors.joining());
        on("<main>" + faint + "</main>", browser -> assertThat(checks.contrast(browser, "dark")).hasSize(25)
                .allMatch(found -> found.startsWith("dark text-contrast: p"))
                .anyMatch(found -> found.endsWith("text=\"faint words with a long end number 24\"")));
    }

    // TODO-CASE An element outside of the window and a cell that a control leaves are told.
    @Test
    void whatLeavesItsBoxIsTold() throws Exception {
        on("<main><div id=\"off\" style=\"position:fixed;left:-20px;top:0\">off</div>"
                + "<table style=\"table-layout:fixed;width:100px\"><tbody><tr><td style=\"width:100px\">"
                + "<button style=\"width:200px\">Wide</button></td></tr></tbody></table></main>", browser -> {
                    assertThat(checks.insideWindow(browser, "#off")).anyMatch(found -> found.startsWith("outside of the window: -20"));
                    assertThat(checks.outOfCells(browser)).anyMatch(found -> found.startsWith("BUTTON ("));
                });
    }

    // TODO-CASE A current link that looks like the others is told, and one that stands out with a ring passes.
    @Test
    void aCurrentLinkThatLooksLikeTheOthersIsTold() throws Exception {
        String style = "<style>a { color: #000; text-decoration: none } a:focus-visible { outline: 3px solid #00f }</style>";
        on(style + "<nav><a href=\"#a\" aria-current=\"page\">A</a> <a href=\"#b\">B</a></nav>", browser -> assertThat(
                checks.currentItemWithoutColor(browser, 0)).singleElement().asString().startsWith("looks like the others: <a"));
        on(style + "<nav><a href=\"#a\" aria-current=\"page\" style=\"background:#ff0\">A</a> <a href=\"#b\">B</a></nav>",
                browser -> assertThat(checks.currentItemWithoutColor(browser, 0)).isEmpty());
    }

    // TODO-CASE A Tab key that cannot get past a part of the page and a focus behind a bar are told.
    @Test
    void aTrappedKeyAndAHiddenFocusAreTold() throws Exception {
        on("<main><button>One</button><button id=\"b\">Two</button>"
                + "<button onkeydown=\"if (event.key === 'Tab') { event.preventDefault(); document.getElementById('b').focus(); }\">"
                + "Three</button></main>", browser -> assertThat(checks.tabOrder(browser))
                        .anyMatch(found -> found.startsWith("the Tab key goes back before it left the page")));
        on("<main><button>Under</button></main><div style=\"position:fixed;top:0;left:0;right:0;height:200px;background:#000\">"
                + "</div>", browser -> assertThat(checks.focusInSight(browser)).singleElement().asString()
                        .startsWith("a bar hides the control that has the focus: <button"));
    }

    // TODO-CASE What axe finds is told with the theme, the name and the whole markup of the element.
    @Test
    void whatAxeFindsIsToldWithTheWholeElement() throws Exception {
        String label = "a long name of the element ".repeat(10).strip();
        String axe = "window.axe = { run: () => Promise.resolve({ violations: [{ id: 'color-contrast', "
                + "nodes: [{ target: ['#it'], html: '<p>' }] }] }) };";
        on("<main><p id=\"it\" aria-label=\"" + label + "\">x</p></main>", browser -> assertThat(checks.axe(browser, axe, "light"))
                .containsExactly("light axe color-contrast: #it \"" + label + "\" <p id=\"it\" aria-label=\"" + label + "\">x</p>"));
    }

    // TODO-CASE A hidden element that hands the focus on is no finding of the rule about hidden elements with the focus; any other
    // element is one, and the guard is one of any other rule.
    @Test
    void aFocusGuardIsNoHiddenElementWithTheFocus() throws Exception {
        String axe = "window.axe = { run: () => Promise.resolve({ violations: ['aria-hidden-focus', 'other'].map((id) => ({ id, "
                + "nodes: ['#guard', '#it'].map((one) => ({ target: [one], html: '' })) })) }) };";
        on("<main><span id=\"guard\" data-guard></span><span id=\"it\"></span></main>", browser -> assertThat(
                checks.axe(browser, axe, "light")).containsExactly("axe aria-hidden-focus: #it <span id=\"it\"></span>",
                        "axe other: #guard <span id=\"guard\" data-guard=\"\"></span>", "axe other: #it <span id=\"it\"></span>"));
    }

    // TODO-CASE Of the rules of axe only the contrast of the colors is asked for in a further theme.
    @Test
    void aFurtherThemeIsAskedForItsColorsAlone() throws Exception {
        String axe = "window.axe = { run: (page, { runOnly }) => Promise.resolve({ violations: [{ id: runOnly.values.join(), "
                + "nodes: [{ target: ['main'], html: '' }] }] }) };";
        on("<main></main>", browser -> {
            assertThat(checks.axeColors(browser, axe, "dark")).containsExactly("dark axe color-contrast: main <main></main>");
            assertThat(checks.axe(browser, axe, "light")).singleElement().asString().startsWith("axe wcag2a,wcag2aa,");
        });
    }

    // TODO-CASE A page that is wider than its window or too many windows long is not bounded.
    @Test
    void aPageBeyondItsBoundsFails() throws Exception {
        on("<main><div style=\"height:3000px;width:900px\">tall</div></main>", browser -> {
            assertThat(PageExtent.problems(browser, 400, 3)).hasSize(2);
            assertThatThrownBy(() -> PageExtent.assertBounded(browser, 400, 3)).isInstanceOf(AssertionError.class)
                    .hasMessageContaining("windows long");
        });
    }

    // TODO-CASE A held request is sent when it is released, and the page shows in between that it waits.
    @Test
    void aRequestIsHeldUntilItIsReleased() throws Exception {
        on("<main><button onclick=\"const bar = document.body.appendChild(document.createElement('i')); bar.id = 'bar';"
                + " const ask = new XMLHttpRequest(); ask.open('GET', '/page'); ask.onload = () => { bar.remove();"
                + " document.body.dataset.came = 'true'; }; ask.send()\">Ask</button></main>", browser -> {
                    RequestHold hold = RequestHold.on(browser, "#bar");
                    hold.press("document.querySelector('button')");
                    assertThat(hold.waiting()).isOne();
                    assertThat(browser.evaluate("Boolean(document.body.dataset.came)").asBoolean()).isFalse();
                    hold.watchForAGap();
                    assertThat(hold.hadAGap()).isFalse();
                    hold.release();
                    assertThat(hold.hadAGap()).isTrue();
                    assertThat(browser.evaluate("document.body.dataset.came").asString()).isEqualTo("true");
                });
    }
}
