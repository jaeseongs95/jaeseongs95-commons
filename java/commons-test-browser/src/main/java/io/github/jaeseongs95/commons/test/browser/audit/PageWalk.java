// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Opens every part of every screen in every window and asks to have each looked at. In each window a screen is reached anew
 * and everything in it is pressed, from the screen as it opens depth first into what each press opens: nothing that was pressed
 * in one window is left out in another. While a screen is walked, no request but a read leaves the page and no form is sent.
 *
 * <p>Found on the way, besides what the caller's look finds: a session that ended, a control that says that it opens something
 * and does not, one that is not there a second time, a part that keeps adding and taking away nodes without input, a press that
 * leads to a path that no screen shows, violations of the content security policy, uncaught exceptions, console errors, and a
 * screen that could not be walked at all, with the whole failure. The errors that a screen says it makes on purpose
 * ({@link Screen#expectedErrors()}) are left out.
 */
public final class PageWalk {

    private static final String NAVIGATION_KEY = "nav:";
    private static final double ANIMATION_SPEED = 50;

    private final WalkRules rules;

    /**
     * A walk by the rules.
     *
     * @param rules how the parts of the pages are told apart
     */
    public PageWalk(WalkRules rules) {
        this.rules = Objects.requireNonNull(rules, "rules");
    }

    /**
     * Every screen in every window, window by window: what the parts of a walk share out ({@link #share}).
     *
     * @param windows the windows
     * @param screens the screens
     * @return the units, in their order
     */
    public static List<Unit> units(List<Window> windows, List<Screen> screens) {
        return windows.stream().flatMap(window -> screens.stream().map(screen -> new Unit(screen.name(), window))).toList();
    }

    /**
     * The units that a part of a walk walks. The screens of one group stay together in each window, as they lead to the same
     * states; the parts together hold every one of {@link #units} once.
     *
     * @param windows the windows
     * @param screens the screens
     * @param part the part
     * @return the units of the part
     */
    public static List<Unit> share(List<Window> windows, List<Screen> screens, Part part) {
        Collection<List<Unit>> groups = screens.stream().collect(Collectors.groupingBy(Screen::group, LinkedHashMap::new,
                Collectors.mapping(screen -> new Unit(screen.name(), windows.getFirst()), Collectors.toList()))).values();
        List<List<Unit>> everywhere = windows.stream().flatMap(window -> groups.stream().map(group ->
                group.stream().map(unit -> new Unit(unit.screen(), window)).toList())).toList();
        return part.of(everywhere).stream().flatMap(List::stream).toList();
    }

    /**
     * Walks the units of {@code part}, several at once, each in a page of its own.
     *
     * @param windows the windows, all of which are walked
     * @param screens the screens, each walked in every window
     * @param part which {@link #share} of the units this run walks
     * @param atOnce the number of pages that are walked at the same time
     * @param browsers makes a fresh page, with cookies and storage of its own ({@link DevToolsBrowser#page}); the walk closes
     *        it. The language and the size of the text of the pages are set here
     * @param look looks at what is shown, which may be the screen as it opens or an opened part, and adds what is wrong; it is
     *        called by several threads at once. A state that several presses or screens of a window lead to is looked at once
     * @return what was done and found
     * @throws IllegalArgumentException when there is nothing to walk, two screens have one name, or the navigation screen of
     *         the rules is not among them
     * @throws InterruptedException when interrupted
     * @throws IllegalStateException when a page cannot be made or closed
     */
    public WalkReport walkEveryWindow(List<Window> windows, List<Screen> screens, Part part, int atOnce,
            Callable<DevToolsBrowser> browsers, BiConsumer<Opened, List<Finding>> look) throws InterruptedException {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(browsers, "browsers");
        Objects.requireNonNull(look, "look");
        if (windows.isEmpty() || screens.isEmpty() || atOnce < 1) {
            throw new IllegalArgumentException("nothing to walk: " + windows.size() + " windows, " + screens.size()
                    + " screens, " + atOnce + " at once");
        }
        Map<String, Screen> byName = byName(screens);
        String navigationScreen = rules.navigationScreen();
        if (navigationScreen != null && !byName.containsKey(navigationScreen)) {
            throw new IllegalArgumentException("no screen is named " + navigationScreen);
        }
        Run run = new Run(byName, browsers, look, share(windows, screens, part));
        try (ExecutorService workers = Executors.newFixedThreadPool(atOnce)) {
            List<Callable<@Nullable Void>> work = Stream.<Callable<@Nullable Void>>generate(() -> run::work).limit(atOnce).toList();
            IllegalStateException failed = null;
            for (Future<@Nullable Void> done : workers.invokeAll(work)) {
                try {
                    done.get();
                } catch (ExecutionException failure) {
                    if (failed == null) {
                        failed = new IllegalStateException("the walk failed", failure.getCause());
                    } else {
                        failed.addSuppressed(failure.getCause());
                    }
                }
            }
            if (failed != null) {
                throw failed;
            }
        }
        return run.report();
    }

    private static Map<String, Screen> byName(List<Screen> screens) {
        Map<String, Screen> byName = new LinkedHashMap<>();
        for (Screen screen : screens) {
            if (byName.put(screen.name(), screen) != null) {
                throw new IllegalArgumentException("two screens are named " + screen.name());
            }
        }
        return byName;
    }

    /** A control as the script of the openers tells it. */
    private record Opener(String key, String name, boolean declares, boolean off) {
    }

    /** What can be opened in a state, and the digests of its mark and of what it looks like. */
    private record State(List<Opener> openers, String mark, String looks) {
    }

    /** What a state that was looked at looks like. */
    private record Looked(Window window, String looks) {
    }

    /** What a press led to, and the state the page is in after it. */
    private record Pressed(String outcome, State state) {
    }

    /** One run of a walk: what its threads share. */
    private final class Run {

        private final Map<String, Screen> screens;
        private final Callable<DevToolsBrowser> browsers;
        private final BiConsumer<Opened, List<Finding>> look;
        private final List<Unit> units;
        private final Queue<Integer> queue;
        private final Map<Integer, List<Finding>> findings = new ConcurrentHashMap<>();
        private final Set<Integer> nothingToOpen = ConcurrentHashMap.newKeySet();
        private final Map<String, Integer> opened = new ConcurrentHashMap<>();
        private final Set<Control> enabled = ConcurrentHashMap.newKeySet();
        private final Set<Control> disabled = ConcurrentHashMap.newKeySet();
        private final Map<Window, FutureTask<Set<String>>> navigation = new ConcurrentHashMap<>();
        /** The states that were looked at, each with its window. */
        private final Set<Looked> looked = ConcurrentHashMap.newKeySet();

        private Run(Map<String, Screen> screens, Callable<DevToolsBrowser> browsers, BiConsumer<Opened, List<Finding>> look,
                List<Unit> units) {
            this.screens = screens;
            this.browsers = browsers;
            this.look = look;
            this.units = units;
            // the navigation is the most there is to press on one screen: begun last, it would run on alone when all else is done
            this.queue = new ConcurrentLinkedQueue<>(IntStream.range(0, units.size()).boxed()
                    .sorted(Comparator.comparing(at -> !units.get(at).screen().equals(rules.navigationScreen()))).toList());
        }

        /** What one thread does: units from the one queue, until there is none. */
        private @Nullable Void work() throws Exception {
            try (Seat seat = new Seat(browsers)) {
                for (Integer at = queue.poll(); at != null; at = queue.poll()) {
                    walk(seat, at);
                }
            }
            return null;
        }

        private void walk(Seat seat, int at) throws Exception {
            Unit unit = units.get(at);
            Screen screen = Objects.requireNonNull(screens.get(unit.screen()));
            List<Finding> found = new ArrayList<>();
            findings.put(at, found);
            try {
                DevToolsBrowser browser = seat.pageFor(screen);
                Walk walk = new Walk(browser, unit.window(), screen, found, navigationOpenedElsewhere(browser, unit.window(), screen, found));
                walk.load();
                State opening = walk.state();
                List<String> marks = new ArrayList<>(List.of(opening.mark()));
                if (walk.isNew(opening)) {
                    walk.look(List.of());
                }
                if (walk.returnTo(List.of(), marks) && walk.search(List.of(), marks, Set.of()) == 0) {
                    nothingToOpen.add(at);
                }
                walk.watched();
            } catch (RuntimeException | AssertionError failure) {
                if (Thread.currentThread().isInterrupted()) {
                    throw failure;
                }
                found.add(walkFailed(unit, failure));
                // the page may be in any state, or gone
                try {
                    seat.leave();
                } catch (ExecutionException | TimeoutException closing) {
                    found.add(walkFailed(unit, closing));
                }
            }
        }

        private Finding walkFailed(Unit unit, Throwable failure) {
            StringWriter text = new StringWriter();
            failure.printStackTrace(new PrintWriter(text));
            return new Finding(unit.screen(), unit.window(), List.of(), "walk-failed", text.toString());
        }

        /** The keys of the navigation that the navigation screen presses in this window, and this screen therefore does not. */
        private Set<String> navigationOpenedElsewhere(DevToolsBrowser browser, Window window, Screen screen, List<Finding> found)
                throws InterruptedException {
            String name = rules.navigationScreen();
            if (name == null || name.equals(screen.name())) {
                return Set.of();
            }
            Screen home = Objects.requireNonNull(screens.get(name));
            if (home.signIn() != screen.signIn()) {
                return Set.of();
            }
            FutureTask<Set<String>> mine = new FutureTask<>(() -> {
                Walk walk = new Walk(browser, window, home, found, Set.of());
                walk.load();
                // what the browser reported so far is of the navigation screen, not of the one that is walked next
                walk.watched();
                Set<String> keys = new HashSet<>();
                for (Opener opener : walk.state().openers()) {
                    if (opener.key().startsWith(NAVIGATION_KEY)) {
                        keys.add(opener.key());
                    }
                }
                return keys;
            });
            FutureTask<Set<String>> task = navigation.putIfAbsent(window, mine);
            if (task == null) {
                task = mine;
                mine.run();
            }
            try {
                return task.get();
            } catch (ExecutionException failure) {
                throw new IllegalStateException("the navigation of " + name + " could not be read", failure.getCause());
            }
        }

        private WalkReport report() {
            List<Finding> all = IntStream.range(0, units.size())
                    .boxed().flatMap(at -> findings.getOrDefault(at, List.of()).stream()).distinct().toList();
            Comparator<Control> order = Comparator.comparing(Control::screen).thenComparing(Control::name);
            Map<String, Integer> counts = new LinkedHashMap<>();
            opened.keySet().stream().sorted().forEach(kind -> counts.put(kind, opened.get(kind)));
            return new WalkReport(all, counts, units,
                    nothingToOpen.stream().sorted().map(units::get).toList(),
                    enabled.stream().sorted(order).collect(Collectors.toCollection(LinkedHashSet::new)),
                    disabled.stream().sorted(order).collect(Collectors.toCollection(LinkedHashSet::new)));
        }

        /** One screen in one window, in one page. */
        private final class Walk {

            private final DevToolsBrowser browser;
            private final Window window;
            private final Screen screen;
            private final List<Finding> found;
            private final Set<String> elsewhere;
            private final Set<String> seen = new HashSet<>();

            private Walk(DevToolsBrowser browser, Window window, Screen screen, List<Finding> found, Set<String> elsewhere) {
                this.browser = browser;
                this.window = window;
                this.screen = screen;
                this.found = found;
                this.elsewhere = elsewhere;
            }

            private void report(List<String> trail, String check, String detail) {
                found.add(new Finding(screen.name(), window, trail, check, detail));
            }

            /** Reaches the screen anew. */
            private void load() {
                browser.setViewport(window.width(), window.height(), window.device());
                Scripts.run(browser, Map.of("cookies", rules.forgottenCookies()), "forget");
                screen.reach().accept(browser);
                browser.settleRequests();
                // the sign-in has nothing to open, so without this a walk whose session ended would find nothing wrong
                if (screen.signIn() != null && rules.signInPath().equals(path())) {
                    report(List.of(), "session", "the session has ended");
                }
                script("read-only");
            }

            private JsonNode script(String... files) {
                return Scripts.run(browser, Map.of("rules", rules.scriptArguments()), files);
            }

            private JsonNode script(Map<String, ?> args, String... files) {
                Map<String, Object> all = new HashMap<>(args);
                all.put("rules", rules.scriptArguments());
                return Scripts.run(browser, all, files);
            }

            private String path() {
                return browser.evaluate("location.pathname").asString();
            }

            /** What can be pressed in the state as it is; what is seen on or off is noted. */
            private State state() {
                return state(script("openers", "state"));
            }

            private State state(JsonNode state) {
                return new State(told(state.path("openers")), state.path("mark").asString(), state.path("looks").asString());
            }

            private List<Opener> told(JsonNode listed) {
                List<Opener> openers = new ArrayList<>();
                for (JsonNode one : listed) {
                    Opener opener = new Opener(one.path("key").asString(), one.path("name").asString(),
                            one.path("declares").asBoolean(), one.path("off").asBoolean());
                    (opener.off() ? disabled : enabled).add(new Control(screen.name(), opener.name()));
                    if (opener.declares() || !rules.neverPressed().matcher(opener.name()).find()) {
                        openers.add(opener);
                    }
                }
                return openers;
            }

            private boolean taken(String key) {
                return seen.contains(key) || elsewhere.contains(key);
            }

            /** Whether no walk of this window has looked at a state that is the same to the last letter. */
            private boolean isNew(State state) {
                return looked.add(new Looked(window, state.looks()));
            }

            private void look(List<String> trail) {
                look.accept(new Opened(browser, window, screen.name(), trail), found);
            }

            /**
             * Goes depth first through what can be opened from the state that the presses of {@code pressed} lead to: each part
             * is pressed, looked at, searched and closed again. {@code marks} tells the state after each number of those presses.
             * The keys of {@code before} are pressed from an earlier state, so they are left out here: after a press that changes
             * what is shown in its place, or that shuts what it stands in, only what is new is pressed. A press that leads back
             * to an earlier state shows nothing new, nor does one that leads to a state which another screen or press has led to:
             * what can be opened in it was pressed there. The answer is how much was opened.
             */
            private int search(List<String> pressed, List<String> marks, Set<String> before) {
                int count = 0;
                State here = state();
                List<Opener> openers = here.openers();
                marks.set(pressed.size(), here.mark());
                Set<String> pressedHere = new HashSet<>(before);
                for (Opener one : openers) {
                    if (!one.off()) {
                        pressedHere.add(one.key());
                    }
                }
                for (Opener opener : openers) {
                    String key = opener.key();
                    if (opener.off() || before.contains(key) || taken(key) || !seen.add(key) || !returnTo(pressed, marks)) {
                        continue;
                    }
                    List<String> next = Stream.concat(pressed.stream(), Stream.of(key)).toList();
                    Pressed press = press(next, marks.get(pressed.size()));
                    if (press == null) {
                        continue;
                    }
                    String outcome = press.outcome();
                    if (opener.declares() && ("nothing".equals(outcome) || "changed".equals(outcome))) {
                        report(next, "did-not-open", "says that it opens something and does not");
                    }
                    if ("nothing".equals(outcome)) {
                        continue;
                    }
                    count++;
                    opened.merge(outcome, 1, Integer::sum);
                    // read before looking changes the window
                    State inside = press.state();
                    if (marks.contains(inside.mark()) || !isNew(inside)) {
                        if (!"changed".equals(outcome)) {
                            close(outcome, next.size());
                        }
                        continue;
                    }
                    boolean more = inside.openers().stream()
                            .anyMatch(one -> !one.off() && !pressedHere.contains(one.key()) && !taken(one.key()));
                    look(next);
                    if (more) {
                        List<String> deeper = new ArrayList<>(marks);
                        deeper.add(inside.mark());
                        if (returnTo(next, deeper)) {
                            count += search(next, deeper, pressedHere);
                        }
                    }
                    if (!"changed".equals(outcome)) {
                        close(outcome, next.size());
                    }
                }
                return count;
            }

            /**
             * Presses the last of {@code trail} in the state that the presses before it lead to. The answer is what that opened,
             * or null when there is nothing to look at: it is not there, which is a finding, or it leads to another page, which
             * the screen of that path shows.
             *
             * @param before the mark of the state in which it is pressed
             */
            private @Nullable Pressed press(List<String> trail, String before) {
                String key = trail.getLast();
                int depth = trail.size();
                String path = path();
                long requests = browser.scriptRequests();
                if (!script(Map.of("key", key, "depth", depth), "openers", "press").asBoolean()) {
                    report(trail, "gone", "not there a second time: " + key);
                    return null;
                }
                drawnAgain(requests);
                JsonNode after = after(path, depth);
                while (browser.scriptRequests() != requests) {
                    // asked for while the page was watched
                    requests = browser.scriptRequests();
                    drawnAgain(-1);
                    after = after(path, depth);
                }
                String now = after.path("path").asString();
                if (!now.equals(path)) {
                    if (!rules.listedPath().test(now)) {
                        report(trail, "unlisted-page", "leads to " + now + ", which no screen shows");
                    }
                    return null;
                }
                if (after.path("changes").asInt() > 0) {
                    report(trail, "still-changing", "nodes are added or taken away without input");
                }
                State state = state(after.path("state"));
                String outcome = after.path("outcome").asString();
                return new Pressed("nothing".equals(outcome) && !state.mark().equals(before) ? "changed" : outcome, state);
            }

            private JsonNode after(String path, int depth) {
                return script(Map.of("path", path, "depth", depth), "openers", "still-changing", "outcome", "state", "after-press");
            }

            /**
             * Waits for the frames and animations of a press and, when it has asked the server for something, for the answer.
             *
             * @param requests the number of requests before the press
             */
            private void drawnAgain(long requests) {
                script("still");
                if (browser.scriptRequests() != requests) {
                    // what a press opens may come with the answer of the server
                    browser.settleRequests();
                    script("still");
                }
            }

            private String mark() {
                return script("openers", "state").path("mark").asString();
            }

            /** Goes back to the address before the last press, where the page went to another one by itself; false when it did not. */
            private boolean wentBack() {
                long requests = browser.scriptRequests();
                if (!script("go-back").asBoolean()) {
                    return false;
                }
                drawnAgain(requests);
                return true;
            }

            /** Puts the page back as it was before it was looked at, and waits until it has drawn that. */
            private void restore() {
                browser.setViewport(window.width(), window.height(), window.device());
                script("still", "restore");
            }

            /** Closes what the press of the depth opened, as a person does; a menu that a press in it has closed is left. */
            private void close(String outcome, int depth) {
                restore();
                long requests = browser.scriptRequests();
                if (!"dialog".equals(outcome) && !"menu".equals(outcome)) {
                    script(Map.of("depth", depth), "back");
                } else if (script(Map.of("depth", depth), "openers", "top").asBoolean()) {
                    browser.press(DevToolsBrowser.Key.ESCAPE);
                }
                drawnAgain(requests);
            }

            /**
             * Brings the page to the state after the presses of {@code keys}; {@code marks} tells the state after each number of
             * them. It goes on from the deepest of these states that the page is in now or comes to when its popups are closed or
             * when it goes back, and reaches the screen anew when it is in none, or when a press leads to another state than
             * before, so that nothing of what was open before is left.
             */
            private boolean returnTo(List<String> keys, List<String> marks) {
                restore();
                // the page may be another one still, whose controls are none of this screen
                int at = marks.lastIndexOf(mark());
                for (int open = popups(); at < 0 && open > 0; open--) {
                    long requests = browser.scriptRequests();
                    browser.press(DevToolsBrowser.Key.ESCAPE);
                    drawnAgain(requests);
                    at = marks.lastIndexOf(mark());
                }
                if (at < 0 && wentBack()) {
                    at = marks.lastIndexOf(mark());
                }
                if (at >= 0 && pressedAgain(keys, marks, at)) {
                    return true;
                }
                load();
                marks.set(0, state().mark());
                for (int i = 0; i < keys.size(); i++) {
                    Pressed press = press(keys.subList(0, i + 1), marks.get(i));
                    if (press == null) {
                        return false;
                    }
                    marks.set(i + 1, press.state().mark());
                }
                return true;
            }

            /** Presses what is left of {@code keys}; false when that leads to another state than the one of {@code marks}. */
            private boolean pressedAgain(List<String> keys, List<String> marks, int from) {
                for (int i = from; i < keys.size(); i++) {
                    Pressed press = press(keys.subList(0, i + 1), marks.get(i));
                    if (press == null || !press.state().mark().equals(marks.get(i + 1))) {
                        return false;
                    }
                }
                return true;
            }

            private int popups() {
                return script("openers", "popups").asInt();
            }

            /** What the browser itself reported about the page, without what the screen makes on purpose. */
            private void watched() {
                reportUnexpected("content security policy", browser.cspViolations());
                reportUnexpected("exception", browser.runtimeExceptions());
                reportUnexpected("console", browser.consoleErrors());
                browser.clearObservedErrors();
            }

            private void reportUnexpected(String check, List<String> errors) {
                errors.stream().filter(screen.expectedErrors().negate()).forEach(error -> report(List.of(), check, error));
            }
        }
    }

    /** The page of one thread, kept while the screens are of one session. */
    private static final class Seat implements AutoCloseable {

        private final Callable<DevToolsBrowser> browsers;
        private @Nullable DevToolsBrowser page;
        private @Nullable Consumer<DevToolsBrowser> signedIn;

        private Seat(Callable<DevToolsBrowser> browsers) {
            this.browsers = browsers;
        }

        /** The page for the screen: a fresh one for a visitor and for another session, signed in. */
        private DevToolsBrowser pageFor(Screen screen) throws Exception {
            Consumer<DevToolsBrowser> signIn = screen.signIn();
            DevToolsBrowser kept = page;
            if (kept != null && signIn != null && signIn == signedIn) {
                return kept;
            }
            leave();
            DevToolsBrowser fresh = browsers.call();
            page = fresh;
            // the copy buttons are pressed like the others: the browser of a person copies when they are pressed
            fresh.allowClipboard();
            // every press waits for the end of the animations it starts, and is looked at after it
            fresh.animationSpeed(ANIMATION_SPEED);
            if (signIn != null) {
                signIn.accept(fresh);
            }
            signedIn = signIn;
            return fresh;
        }

        private void leave() throws ExecutionException, TimeoutException {
            DevToolsBrowser left = page;
            page = null;
            signedIn = null;
            if (left != null) {
                left.close();
            }
        }

        @Override
        public void close() throws ExecutionException, TimeoutException {
            leave();
        }
    }
}
