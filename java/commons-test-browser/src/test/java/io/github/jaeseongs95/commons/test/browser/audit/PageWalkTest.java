// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.test.browser.Browsers;
import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser.Device;
import io.github.jaeseongs95.commons.test.browser.TestBrowser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the walk presses, and what it finds on pages that have a defect planted behind what has to be pressed. */
@Tag("browser")
@VeridgerKind("INT")
class PageWalkTest {

    @TempDir
    static Path work;

    @RegisterExtension
    static final TestBrowser BROWSER = TestBrowser.ofPages(Browsers.SETTINGS, Browsers.PAGES, () -> work, 1280, 800);

    private static final Window WIDE = new Window(Device.DESKTOP, 1280, 800);
    private static final Window NARROW = new Window(Device.DESKTOP, 400, 800);

    /** Reports every shown element that says that it is a defect. */
    private static final BiConsumer<Opened, List<Finding>> DEFECTS =
            (opened, found) -> found.addAll(opened.findings("defect", shownDefects(opened.browser())));

    private static final String SCRIPT = """
            <script>
            const add = (html) => document.querySelector('main').insertAdjacentHTML('beforeend', html);
            const defect = (name) => add('<p data-defect="' + name + '">' + name + '</p>');
            const popup = (role, html) => document.body.insertAdjacentHTML('beforeend',
                '<div role="' + role + '" aria-label="' + role + '">' + html + '</div>');
            document.addEventListener('keydown', (event) => {
              if (event.key === 'Escape') [...document.querySelectorAll('[role=dialog], [role=menu]')].at(-1)?.remove();
            });
            </script>""";

    private static final String LONG = "A button whose name is the same for more than sixty characters and ";

    private static final String PARTS = SCRIPT + """
            <style>.narrow { display: none } @media (max-width: 500px) { .narrow { display: inline } .wide { display: none } }</style>
            <main>
            <button onclick="defect('in place')">Widen</button>
            <label><input type="checkbox" onchange="document.getElementById('bulk').hidden = !this.checked">Select</label>
            <button id="bulk" hidden onclick="defect('bulk')">Bulk</button>
            <button onclick="defect('first')">%sfirst</button>
            <button onclick="defect('second')">%ssecond</button>
            <table><caption>Rows</caption><tbody>
            <tr data-state="open"><td><button aria-haspopup="menu"
              onclick="popup('menu', '<p data-defect=open-menu>m</p>')">More</button></td></tr>
            <tr data-state="closed"><td><button aria-haspopup="menu"
              onclick="popup('menu', '<p data-defect=closed-menu>m</p>')">More</button></td></tr>
            </tbody></table>
            <button aria-haspopup="dialog" onclick="popup('dialog', '<div role=tablist><button role=tab aria-selected=true>One</button>'
              + '<button role=tab aria-selected=false onclick=&quot;this.setAttribute(\\'aria-selected\\', \\'true\\');'
              + 'this.insertAdjacentHTML(\\'afterend\\', \\'<p data-defect=tab>t</p>\\')&quot;>Two</button></div>')">Add</button>
            <button class="narrow" onclick="defect('narrow only')">Narrow</button>
            <button class="wide" onclick="defect('wide only')">Wide</button>
            <button onclick="defect('destroyed')">Delete all</button>
            <button disabled>Off</button>
            <form method="post"><button>Send</button></form>
            <button onclick="fetch('/page', { method: 'POST' })">Write</button>
            </main>""".formatted(LONG, LONG);

    private static final Consumer<DevToolsBrowser> SIGN_IN = _ -> { };

    private static List<String> shownDefects(DevToolsBrowser page) {
        return Scripts.texts(page.evaluate("[...document.querySelectorAll('[data-defect]')]"
                + ".filter((one) => one.checkVisibility()).map((one) => one.dataset.defect)"));
    }

    private static Screen screen(Site site, String name, String path) {
        return new Screen(name, SIGN_IN, browser -> browser.open(site.url(path)));
    }

    private static WalkReport walk(WalkRules rules, List<Window> windows, List<Screen> screens, Part part)
            throws InterruptedException {
        return new PageWalk(rules).walkEveryWindow(windows, screens, part, 2, () -> BROWSER.get().page(1280, 800), DEFECTS);
    }

    // TODO-CASE Every window presses everything anew, also what changes in place, boxes to tick, names alike to the 60th
    // character, the menus of rows in different states and what only one window shows, and no press writes.
    @Test
    void everyWindowPressesEveryPart() throws Exception {
        try (Site site = new Site().page("/page", PARTS)) {
            WalkReport report = walk(Site.rules(Map.of("/page", true), null), List.of(WIDE, NARROW),
                    List.of(screen(site, "parts", "/page")), Part.whole());

            List<String> both = List.of("in place", "bulk", "first", "second", "open-menu", "closed-menu", "tab");
            for (Window window : List.of(WIDE, NARROW)) {
                String own = window.equals(WIDE) ? "wide only" : "narrow only";
                assertThat(report.findings().stream().filter(one -> one.window().equals(window)).map(Finding::detail).distinct())
                        .as("found in %s", window)
                        .containsExactlyInAnyOrderElementsOf(Stream.concat(both.stream(), Stream.of(own)).toList());
            }
            assertThat(report.findings()).allMatch(one -> "defect".equals(one.check()));
            assertThat(report.findings()).anyMatch(one -> "tab".equals(one.detail()) && one.trail().size() == 2);
            assertThat(report.opened()).containsKeys("tab", "dialog", "menu", "changed");
            assertThat(report.walked()).containsExactly(new Unit("parts", WIDE), new Unit("parts", NARROW));
            assertThat(report.nothingToOpen()).isEmpty();
            assertThat(report.disabled()).containsExactly(new Control("parts", "Off"));
            assertThat(report.enabled()).contains(new Control("parts", "Widen"), new Control("parts", "Delete all"));
            assertThat(site.writes).hasValue(0);
        }
    }

    // TODO-CASE A control that opens nothing, a part that keeps changing, a control gone the second time and a press that
    // leads to an unlisted page are told.
    @Test
    void whatIsWrongWithAPressIsTold() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        String still = SCRIPT + """
                <main><button aria-haspopup="dialog">Dead</button>
                <button aria-haspopup="dialog" onclick="popup('dialog', 'x'); const box = document.body.lastElementChild;
                  const grow = () => { if (box.isConnected) { box.append(document.createElement('i'));
                  requestAnimationFrame(grow); } }; grow()">Restless</button>
                <button onclick="history.pushState({}, '', '/elsewhere')">Leave</button></main>""";
        try (Site site = new Site().page("/page", still).page("/once", () -> loads.getAndIncrement() == 0
                ? SCRIPT + "<main><button onclick=\"defect('a')\">A</button><button>B</button></main>"
                : SCRIPT + "<main><button onclick=\"defect('a')\">A</button></main>")) {
            WalkReport report = walk(Site.rules(Map.of("/page", true, "/once", true), null), List.of(WIDE),
                    List.of(screen(site, "press", "/page"), screen(site, "once", "/once")), Part.whole());

            assertThat(report.findings().stream().filter(one -> !"defect".equals(one.check()))
                    .map(one -> tuple(one.screen(), one.check())).toList())
                    .containsExactlyInAnyOrder(tuple("press", "did-not-open"), tuple("press", "still-changing"),
                            tuple("press", "unlisted-page"), tuple("once", "gone"));
        }
    }

    // TODO-CASE A session that ended, a screen that cannot be reached and what the browser reports are told with the whole
    // failure, and a visitor's screen of the sign-in page passes.
    @Test
    void whatIsWrongWithAScreenIsTold() throws Exception {
        String reason = "no such record ".repeat(30).strip();
        try (Site site = new Site().page("/login", "<main>Sign in</main>")
                .page("/error", "<main>x</main><script>console.error('broken ' + 'page')</script>")) {
            List<Screen> screens = List.of(screen(site, "ended", "/login"), screen(site, "error", "/error"),
                    new Screen("visitor", null, browser -> browser.open(site.url("/login"))),
                    new Screen("unreachable", SIGN_IN, _ -> {
                        throw new IllegalStateException(reason);
                    }));

            WalkReport report = walk(Site.rules(Map.of("/login", true, "/error", true), null), List.of(WIDE), screens, Part.whole());

            assertThat(report.findings().stream().map(one -> tuple(one.screen(), one.check())).toList()).containsExactly(tuple("ended", "session"),
                    tuple("error", "console"), tuple("unreachable", "walk-failed"));
            assertThat(report.findings().get(2).detail()).contains(reason, "IllegalStateException", "\tat ");
            assertThat(report.nothingToOpen().stream().map(Unit::screen).toList()).containsExactly("ended", "error", "visitor");
        }
    }

    // TODO-CASE The errors that a screen makes on purpose are left out for that screen alone, also when another screen opens it
    // to read its navigation, and a screen at which none of them comes up passes.
    @Test
    void theErrorsThatAScreenMakesOnPurposeAreLeftOut() throws Exception {
        String failing = "<main>x</main><script>console.error('wanted failure'); console.error('other failure')</script>"
                + "<script>throw new Error('wanted exception')</script>";
        try (Site site = new Site().page("/failing", failing).page("/quiet", "<main>x</main>")) {
            Predicate<String> wanted = error -> error.contains("wanted");
            List<Screen> screens = List.of(screen(site, "plain", "/failing"), screen(site, "declared", "/failing").expecting(wanted),
                    screen(site, "quiet", "/quiet").expecting(wanted));

            WalkReport report = new PageWalk(Site.rules(Map.of("/failing", true, "/quiet", true), "declared")).walkEveryWindow(
                    List.of(WIDE), screens, Part.whole(), 1, () -> BROWSER.get().page(1280, 800), DEFECTS);

            assertThat(report.findings().stream().map(one -> tuple(one.screen(), one.check(),
                    one.detail().contains("wanted") ? "wanted" : "other")).toList())
                    .containsExactlyInAnyOrder(tuple("plain", "console", "wanted"), tuple("plain", "console", "other"),
                            tuple("plain", "exception", "wanted"), tuple("declared", "console", "other"));
        }
    }

    // TODO-CASE Rules without their navigation screen are the same otherwise, and walk screens among which it is not.
    @Test
    void aWalkWithoutTheNavigationScreenPressesEveryNavigation() throws Exception {
        String nav = SCRIPT + "<nav><button onclick=\"defect('navigation')\">Menu</button></nav><main></main>";
        try (Site site = new Site().page("/b", nav)) {
            WalkRules rules = Site.rules(Map.of("/b", true), "a");

            WalkRules narrowed = rules.withoutNavigationScreen();

            assertThat(narrowed.navigationScreen()).isNull();
            assertThat(narrowed).usingRecursiveComparison().ignoringFields("navigationScreen").isEqualTo(rules);
            WalkReport report = walk(narrowed, List.of(WIDE), List.of(screen(site, "b", "/b")), Part.whole());
            assertThat(report.findings().stream().map(Finding::detail).toList()).containsExactly("navigation");
        }
    }

    // TODO-CASE What the navigation opens is pressed on the navigation screen alone, whatever the order of the screens.
    @Test
    void theNavigationIsPressedOnOneScreen() throws Exception {
        String nav = SCRIPT + "<nav><button onclick=\"defect('navigation')\">Menu</button>%s</nav><main></main>";
        try (Site site = new Site().page("/a", nav.formatted(""))
                .page("/b", nav.formatted("<button onclick=\"defect('of b')\">More of b</button>"))) {
            WalkReport report = walk(Site.rules(Map.of("/a", true, "/b", true), "a"), List.of(WIDE, NARROW),
                    List.of(screen(site, "b", "/b"), screen(site, "a", "/a")), Part.whole());

            assertThat(report.findings().stream().map(one -> tuple(one.screen(), one.detail(), one.window())).toList())
                    .containsExactlyInAnyOrder(
                    tuple("a", "navigation", WIDE), tuple("a", "navigation", NARROW), tuple("b", "of b", WIDE),
                    tuple("b", "of b", NARROW));
        }
    }

    // TODO-CASE A screen is reached again only when a press has left something behind, not when closing what it opened
    // brought the state before it back.
    @Test
    void aScreenIsReachedAgainOnlyWhenSomethingWasLeft() throws Exception {
        String dialogs = SCRIPT + "<main><button aria-haspopup=\"dialog\" onclick=\"popup('dialog', 'x')\">One</button>"
                + "<button aria-haspopup=\"dialog\" onclick=\"popup('dialog', 'y')\">Two</button></main>";
        String ticks = SCRIPT + "<main><button aria-haspopup=\"dialog\" onclick=\"popup('dialog', '<label><input type=checkbox>A</label>"
                + "<label><input type=checkbox>B</label>')\">Choose</button></main>";
        String keeping = "<main><button onclick=\"localStorage.setItem('left', 'behind')\">Keep</button><button>Other</button></main>";
        try (Site site = new Site().page("/dialogs", dialogs).page("/ticks", ticks).page("/keeping", keeping)) {
            for (Map.Entry<String, Integer> expected : Map.of("/dialogs", 1, "/ticks", 1, "/keeping", 2).entrySet()) {
                AtomicInteger reached = new AtomicInteger();
                Screen screen = new Screen("page", SIGN_IN, browser -> {
                    reached.incrementAndGet();
                    browser.open(site.url(expected.getKey()));
                });

                WalkReport report = walk(Site.rules(Map.of(expected.getKey(), true), null), List.of(WIDE), List.of(screen),
                        Part.whole());

                assertThat(report.findings()).as(expected.getKey()).isEmpty();
                assertThat(reached).as("reached %s", expected.getKey()).hasValue(expected.getValue());
            }
        }
    }

    // TODO-CASE A control of a popup that shuts it leads back to the page: the walk does not go on from there, where every later
    // control would be reached through the popup, and still presses each of them.
    @Test
    void thePageIsNotSearchedThroughAPopupThatShuts() throws Exception {
        String page = SCRIPT + "<main><button aria-haspopup=\"dialog\" onclick=\"popup('dialog', "
                + "'<button onclick=this.parentElement.remove()>Close</button>')\">Open</button>"
                + "<button onclick=\"defect('one')\">One</button><button onclick=\"defect('two')\">Two</button></main>";
        try (Site site = new Site().page("/page", page)) {
            List<List<String>> looked = new CopyOnWriteArrayList<>();
            BiConsumer<Opened, List<Finding>> look = (opened, found) -> {
                looked.add(opened.trail());
                DEFECTS.accept(opened, found);
            };

            WalkReport report = new PageWalk(Site.rules(Map.of("/page", true), null)).walkEveryWindow(List.of(WIDE),
                    List.of(screen(site, "page", "/page")), Part.whole(), 1, () -> BROWSER.get().page(1280, 800), look);

            assertThat(report.findings().stream().map(one -> tuple(one.detail(), one.trail().size())).toList())
                    .containsExactlyInAnyOrder(tuple("one", 1), tuple("two", 1));
            assertThat(looked).as("the page, the popup and what each control shows, once").extracting(List::size)
                    .containsExactly(0, 1, 1, 1);
        }
    }

    // TODO-CASE A state that two screens of a window lead to is looked at once, whatever the query of its address is and the
    // browser keeps, and in another window again.
    @Test
    void aStateThatTwoScreensLeadToIsLookedAtOnce() throws Exception {
        String list = SCRIPT + "<main><p>%s</p><button onclick=\"history.pushState({}, '', location.search + '&open'); "
                + "sessionStorage.setItem('key', crypto.randomUUID()); "
                + "document.querySelector('p').textContent = 'open ones'; defect('filtered')\">Open ones</button></main>";
        try (Site site = new Site().page("/list", list.formatted("first page")).page("/list-2", list.formatted("second page"))) {
            WalkReport report = new PageWalk(Site.rules(Map.of("/list", true, "/list-2", true), null)).walkEveryWindow(
                    List.of(WIDE, NARROW), List.of(new Screen("list", "list", SIGN_IN, page -> page.open(site.url("/list?page=1"))),
                            new Screen("list-2", "list", SIGN_IN, page -> page.open(site.url("/list?page=2")))),
                    Part.whole(), 1, () -> BROWSER.get().page(1280, 800), DEFECTS);

            assertThat(report.findings().stream().map(Finding::window).toList()).containsExactlyInAnyOrder(WIDE, NARROW);
            assertThat(report.opened()).containsEntry("changed", 4);
        }
    }

    // TODO-CASE The same popup over two forms of a page is pressed through once; over a page of another address it is again.
    @Test
    void aPopupOverTwoFormsOfAPageIsPressedOnce() throws Exception {
        String list = SCRIPT + "<main><p>%s</p><button aria-haspopup=\"dialog\" onclick=\"popup('dialog', '<button "
                + "onclick=&quot;defect(\\'inside\\')&quot;>Inside</button>')\">Add</button></main>";
        try (Site site = new Site().page("/list", list.formatted("first page")).page("/other", list.formatted("first page"))) {
            List<Screen> screens = List.of(new Screen("list", "list", SIGN_IN, page -> page.open(site.url("/list"))),
                    new Screen("list-2", "list", SIGN_IN, page -> {
                        page.open(site.url("/list?page=2"));
                        page.evaluate("document.querySelector('p').textContent = 'second page'");
                    }), new Screen("other", SIGN_IN, page -> page.open(site.url("/other"))));
            WalkReport report = new PageWalk(Site.rules(Map.of("/list", true, "/other", true), null)).walkEveryWindow(List.of(WIDE),
                    screens, Part.whole(), 1, () -> BROWSER.get().page(1280, 800), DEFECTS);

            assertThat(report.findings().stream().filter(one -> "inside".equals(one.detail())).map(Finding::screen).toList())
                    .containsExactlyInAnyOrder("list", "other");
            assertThat(report.opened()).containsEntry("dialog", 3).containsEntry("changed", 2);
        }
    }

    // TODO-CASE A press that goes to another address of the page is undone by going back, without reaching the screen again.
    @Test
    void anAddressThatWasGoneToIsGoneBackFrom() throws Exception {
        String page = SCRIPT + """
                <main><p>all</p><button onclick="filter('a')">A</button><button onclick="filter('b')">B</button></main>
                <script>
                const show = () => { document.querySelector('p').textContent = new URLSearchParams(location.search).get('f') ?? 'all'; };
                const filter = (f) => { history.pushState({}, '', '?f=' + f); show(); };
                addEventListener('popstate', show);
                </script>""";
        try (Site site = new Site().page("/page", page)) {
            AtomicInteger reached = new AtomicInteger();
            Screen screen = new Screen("page", SIGN_IN, browser -> {
                reached.incrementAndGet();
                browser.open(site.url("/page"));
            });

            WalkReport report = walk(Site.rules(Map.of("/page", true), null), List.of(WIDE), List.of(screen), Part.whole());

            assertThat(report.findings()).isEmpty();
            assertThat(report.opened()).containsEntry("changed", 2);
            assertThat(reached).hasValue(1);
        }
    }

    // TODO-CASE The screens of one group stay in one part, and the parts together hold every screen in every window once.
    @Test
    void theScreensOfAGroupStayTogether() {
        Consumer<DevToolsBrowser> reach = _ -> { };
        List<Screen> screens = List.of(new Screen("list", "list", null, reach), new Screen("other", null, reach),
                new Screen("list-2", "list", null, reach));
        List<Window> windows = List.of(WIDE, NARROW);

        List<List<Unit>> shares = Stream.of(1, 2, 3).map(index -> PageWalk.share(windows, screens, new Part(index, 3))).toList();

        assertThat(shares.stream().flatMap(List::stream).toList())
                .containsExactlyInAnyOrderElementsOf(PageWalk.units(windows, screens));
        assertThat(shares.getFirst()).containsExactly(new Unit("list", WIDE), new Unit("list-2", WIDE), new Unit("other", NARROW));
    }

    // TODO-CASE The parts of a walk together walk every screen in every window once.
    @Test
    void thePartsTogetherWalkEverything() throws Exception {
        try (Site site = new Site().page("/page", "<main>nothing to press</main>")) {
            List<Screen> screens = List.of(screen(site, "one", "/page"), screen(site, "two", "/page"), screen(site, "three", "/page"));
            List<Unit> walked = new ArrayList<>();
            for (int index = 1; index <= 2; index++) {
                walked.addAll(walk(Site.rules(Map.of("/page", true), null), List.of(WIDE, NARROW), screens, new Part(index, 2))
                        .walked());
            }

            assertThat(walked).containsExactlyInAnyOrderElementsOf(PageWalk.units(List.of(WIDE, NARROW), screens));
        }
    }
}
