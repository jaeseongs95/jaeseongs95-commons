// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.test.Awaiting;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A page of a headless Chrome, Chromium or Edge ({@link HeadlessBrowser}), driven over the Chrome DevTools Protocol with the
 * WebSocket client of the JDK: a page whose viewport, mobile/touch emulation, color scheme and reduced motion can be switched
 * deterministically without restarting the browser. A page shows its scroll bars as a person sees them. {@link #start} opens the first page; {@link #page}
 * opens more in the same browser, each with cookies, storage and a cache of its own, so that the tests of a
 * class need one browser and see nothing of each other. The
 * browser and its profile are removed by {@link HeadlessBrowser#run} when the browser ends, which {@link #close} of the first
 * page asks for.
 */
public final class DevToolsBrowser implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** The event of the browser that a document has reached a step of its life, such as {@code load}, with the loader of the document. */
    private static final String LIFECYCLE = "Page.lifecycleEvent";
    /** The lowest HTTP status of a refused request, and of a fault of the server. */
    private static final int REFUSAL = 400;
    private static final int SERVER_FAULT = 500;
    /**
     * Keeps the document that is left from asking for more: the browser takes the emulated device away from it before its scripts
     * end, so the server would see the request of another browser and end the session.
     */
    private static final String ASK_NO_MORE = """
            (() => {
              XMLHttpRequest.prototype.send = () => {};
              window.fetch = () => new Promise(() => {});
            })()""";
    /** Collects the violations of the content security policy of a document under the name {@code %1$s} of its window. */
    private static final String VIOLATION_CAPTURE = """
            (() => {
              if (window.%1$s) { return; }
              window.%1$s = [];
              window.addEventListener("securitypolicyviolation", (event) => {
                const directive = event.effectiveDirective || event.violatedDirective || "unknown";
                const blocked = event.blockedURI || "inline";
                const disposition = event.disposition || "enforce";
                window.%1$s.push(directive + " blocked=" + blocked + " (" + disposition + ")");
              }, true);
            })();
            """;

    private final Running browser;
    /** How long one thing of the browser is waited for ({@link BrowserSettings#stuck()}). */
    private final Duration stuck;
    private final Channel channel;
    /** The id of the cookies, storage and cache that the page has for itself; null for the first page of the browser. */
    private final @Nullable String storage;
    private final Map<String, CompletableFuture<JsonNode>> events = new ConcurrentHashMap<>();
    /** The requests of the scripts of the page that have no end yet, by the id of the request. */
    private final Map<String, ScriptRequest> requests = new ConcurrentHashMap<>();
    /** The number of requests that scripts of the page have started. */
    private final AtomicLong scriptRequests = new AtomicLong();
    /** The height of the window as it was set last, and zero before that. */
    private int height;
    private final List<String> logErrors = new CopyOnWriteArrayList<>();
    private final List<String> runtimeExceptions = new CopyOnWriteArrayList<>();
    private final List<String> cspLogViolations = new CopyOnWriteArrayList<>();
    /** The frame of the page itself: the documents of frames inside it are not waited for. */
    private volatile String pageFrame = "";
    private int width;
    private Device device = Device.DESKTOP;
    /** The HTTP status from which the document that is waited for fails; set before the page is asked for. */
    private volatile int failingStatus = SERVER_FAULT;
    /** The address of the last document the page asked for. */
    private volatile String documentUrl = "";
    /**
     * The loader of the document that is waited for, empty until the page asks for it. The page before it can still tell of its own
     * load after the new document was answered; each document has a loader of its own.
     */
    private volatile String awaitedLoader = "";

    private DevToolsBrowser(Running browser, URI page, @Nullable String storage, int width)
            throws InterruptedException, ExecutionException, TimeoutException {
        this.browser = browser;
        this.stuck = browser.settings().stuck();
        this.storage = storage;
        this.width = width;
        this.channel = Channel.open(browser.http(), page, stuck, this::receive, this::lose);
    }

    /**
     * Starts the browser with its profile in {@code work} and opens its first page at the given width and height. The test fails when the machine has no browser.
     *
     * @param settings how the browser is found and waited for
     * @param pages what the pages are told
     * @param work an existing temporary folder of the test, which gets the profile and the output of the browser
     * @param width the width of the page
     * @param height the height of the page
     * @return the first page
     * @throws IOException when the browser cannot be started
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when the browser ends instead of answering
     * @throws TimeoutException when the browser does not answer
     */
    public static DevToolsBrowser start(BrowserSettings settings, PageSettings pages, Path work, int width, int height)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Path profile = work.resolve("profile");
        Files.createDirectories(profile);
        List<String> command = new ArrayList<>(List.of(HeadlessBrowser.executable(settings.executables()), "--headless=new", "--disable-gpu",
                "--force-device-scale-factor=1", "--force-color-profile=srgb", "--lang=" + pages.locale(),
                // Windows gives the process of a page that is not in view the lowest priority: on a busy machine it does not get to end
                "--disable-backgrounding-occluded-windows", "--disable-renderer-backgrounding",
                "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync",
                // what the emulation of a page does not reach, such as a worker, has the name of a desktop too
                "--user-agent=" + Device.DESKTOP.userAgent(),
                "--window-size=" + width + "," + height, "--remote-debugging-address=127.0.0.1",
                "--remote-debugging-port=0", "--user-data-dir=" + profile, "about:blank"));
        // A thread of its own waits for the end of the browser. A thread of the common pool would be taken from the HTTP client,
        // which opens the channels on that pool: on a machine with four processors the pool has only three threads.
        FutureTask<@Nullable Void> process = new FutureTask<>(() -> {
            HeadlessBrowser.run(List.copyOf(command), work.resolve("browser.out"), work.resolve("browser.err"), profile, settings.lifetime(), settings.endWait());
            return null;
        });
        Thread keeper = Thread.ofPlatform().daemon().name("browser-keeper").start(process);
        HttpClient http = HttpClient.newHttpClient();
        boolean handedOff = false;
        try {
            List<String> active = activePort(profile.resolve("DevToolsActivePort"), process, settings.stuck());
            int port = Integer.parseInt(active.getFirst().strip());
            Channel channel = Channel.open(http, URI.create("ws://127.0.0.1:" + port + active.get(1).strip()), settings.stuck(),
                    (_, _) -> { }, _ -> { });
            Running running = new Running(settings, pages, process, keeper, http, port, channel);
            DevToolsBrowser first = new DevToolsBrowser(running, pageSocket(http, port, settings.stuck()), null, width);
            first.prepare(height);
            handedOff = true;
            return first;
        } finally {
            if (!handedOff) {
                http.shutdownNow();
                // The interrupted keeper stops the processes of the browser and removes the profile.
                process.cancel(true);
                keeper.join(settings.stuck());
            }
        }
    }

    /**
     * Opens another page in this browser, made like the first page of {@link #start}, with cookies, storage and a cache of its
     * own. Closing it closes only this page.
     *
     * @param pageWidth the width of the page
     * @param pageHeight the height of the page
     * @return the page
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when the browser does not open the page
     * @throws TimeoutException when the browser does not answer
     */
    public DevToolsBrowser page(int pageWidth, int pageHeight) throws InterruptedException, ExecutionException, TimeoutException {
        DevToolsBrowser page = blankPage(pageWidth);
        page.prepare(pageHeight);
        return page;
    }

    /** An empty page in a window of its own that takes the keys as the window in front does, whichever window that is. */
    private DevToolsBrowser blankPage(int pageWidth) throws InterruptedException, ExecutionException, TimeoutException {
        String own = browser.channel().call("Target.createBrowserContext", object()).path("browserContextId").asString();
        String target = browser.channel().call("Target.createTarget", object().put("url", "about:blank")
                .put("browserContextId", own)).path("targetId").asString();
        DevToolsBrowser page = new DevToolsBrowser(browser,
                URI.create("ws://127.0.0.1:" + browser.port() + "/devtools/page/" + target), own, pageWidth);
        page.call("Emulation.setFocusEmulationEnabled", object().put("enabled", true));
        return page;
    }

    /**
     * The port the browser listens on and the path of its own socket, from the file it writes into its profile once it listens.
     * The browser writes the file after it has started, so it is read again until it holds both or the browser has ended.
     */
    private static List<String> activePort(Path file, Future<@Nullable Void> process, Duration stuck)
            throws InterruptedException, ExecutionException {
        AtomicReference<@Nullable List<String>> found = new AtomicReference<>();
        AtomicReference<@Nullable IOException> lastError = new AtomicReference<>();
        Awaiting.within(() -> {
            if (process.isDone()) {
                return true;
            }
            try {
                if (Files.isRegularFile(file)) {
                    List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
                    if (lines.size() >= 2 && !lines.getFirst().isBlank() && lines.get(1).startsWith("/")) {
                        found.set(lines);
                        return true;
                    }
                }
            } catch (IOException e) {
                lastError.set(e);
            }
            return false;
        }, stuck);
        List<String> lines = found.get();
        if (lines != null) {
            return lines;
        }
        if (process.isDone()) {
            process.get();
        }
        throw new IllegalStateException("the browser wrote no DevTools port within " + stuck, lastError.get());
    }

    private static URI pageSocket(HttpClient http, int port, Duration stuck) throws IOException, InterruptedException {
        HttpResponse<String> list = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/list"))
                .timeout(stuck).GET().build(), HttpResponse.BodyHandlers.ofString());
        for (JsonNode target : JSON.readTree(list.body())) {
            if ("page".equals(target.path("type").asString())) {
                return URI.create(target.path("webSocketDebuggerUrl").asString());
            }
        }
        throw new IllegalStateException("the browser has no page: " + list.body());
    }

    /** Gives the page its size and has the browser tell what happens in it. */
    private void observe(int height) {
        call("Page.enable", JSON.createObjectNode());
        call("Page.setLifecycleEventsEnabled", object().put("enabled", true));
        pageFrame = call("Page.getFrameTree", JSON.createObjectNode()).path("frameTree").path("frame").path("id").asString();
        call("Page.bringToFront", JSON.createObjectNode());
        call("Runtime.enable", JSON.createObjectNode());
        call("Log.enable", JSON.createObjectNode());
        call("Network.enable", JSON.createObjectNode());
        metrics(height);
    }

    private void prepare(int height) {
        PageSettings pages = browser.pages();
        observe(height);
        call("Page.addScriptToEvaluateOnNewDocument", object().put("source", VIOLATION_CAPTURE.formatted(pages.violationsGlobal())));
        call("Emulation.setTimezoneOverride", object().put("timezoneId", pages.timeZone()));
        emulateMedia("light", "none");
        setLanguage(pages.locale(), pages.acceptLanguage());
    }

    /** Waits at least the given number of frames until the page has the device and the width of the window (at most 30 frames). */
    private static final String FRAMES_OF_THE_VIEWPORT = """
            new Promise((resolve) => {
              let frames = 0;
              function check() {
                void document.documentElement.offsetWidth;
                frames++;
                const pointerOk = window.matchMedia("(pointer: coarse)").matches === %2$s;
                const widthOk = Math.abs(window.innerWidth - %3$d) <= 1;
                if ((pointerOk && widthOk && frames >= %1$d) || frames >= 30) {
                  resolve(true);
                } else {
                  requestAnimationFrame(check);
                }
              }
              requestAnimationFrame(check);
            })""";

    /** What a browser says it runs on; a tablet of Android names itself only by leaving out that it is mobile. */
    public enum Device {
        /** A computer with a mouse. */
        DESKTOP("X11; Linux x86_64", "Linux", false, false),
        /** A tablet with a touch screen. */
        TABLET("Linux; Android 10; K", "Android", false, true),
        /** A telephone with a touch screen. */
        PHONE("Linux; Android 10; K", "Android", true, true);

        private final String system;
        private final String platform;
        private final boolean mobile;
        private final boolean touch;

        Device(String system, String platform, boolean mobile, boolean touch) {
            this.system = system;
            this.platform = platform;
            this.mobile = mobile;
            this.touch = touch;
        }

        private String userAgent() {
            return "Mozilla/5.0 (" + system + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 " + (mobile ? "Mobile " : "")
                    + "Safari/537.36";
        }
    }

    /**
     * Switches the viewport size, mobile/coarse-pointer emulation, and matching User-Agent/Client-Hint headers. A page that has
     * them already is left as it is.
     *
     * @param newWidth the width
     * @param newHeight the height
     * @param newDevice the device
     */
    public void setViewport(int newWidth, int newHeight, Device newDevice) {
        if (newWidth == width && newHeight == height && newDevice == device) {
            return;
        }
        emulate(newWidth, newHeight, newDevice);
        evaluate(FRAMES_OF_THE_VIEWPORT.formatted(2, newDevice.touch, newWidth));
        settle();
    }

    private void emulate(int newWidth, int newHeight, Device newDevice) {
        this.width = newWidth;
        this.height = newHeight;
        this.device = newDevice;
        ObjectNode uaParams = object().put("userAgent", device.userAgent());
        ObjectNode meta = uaParams.putObject("userAgentMetadata");
        meta.put("platform", device.platform);
        meta.put("platformVersion", "6.0");
        meta.put("architecture", "x86");
        meta.put("model", device.mobile ? "Mobile" : "");
        meta.put("mobile", device.mobile);
        call("Emulation.setUserAgentOverride", uaParams);
        ObjectNode touch = object().put("enabled", device.touch);
        if (device.touch) {
            touch.put("maxTouchPoints", 5);
        }
        call("Emulation.setTouchEmulationEnabled", touch);
        call("Emulation.setDeviceMetricsOverride", object().put("width", width).put("height", newHeight)
                .put("deviceScaleFactor", 1).put("mobile", device.touch));
    }

    /**
     * Draws the pages in the forced colors of a high contrast theme ({@code forced-colors: active}) of a light or a dark
     * system.
     *
     * @param scheme {@code "light"} or {@code "dark"}
     */
    public void forceColors(String scheme) {
        emulateMedia(scheme, "active");
    }

    private void emulateMedia(String scheme, String forcedColors) {
        ObjectNode media = object();
        media.putArray("features").add(object().put("name", "prefers-color-scheme").put("value", scheme))
                .add(object().put("name", "prefers-reduced-motion").put("value", "reduce"))
                .add(object().put("name", "forced-colors").put("value", forcedColors));
        call("Emulation.setEmulatedMedia", media);
    }

    /**
     * Switches the emulated browser locale and {@code Accept-Language} header.
     *
     * @param locale the locale
     * @param acceptLanguage the header
     */
    public void setLanguage(String locale, String acceptLanguage) {
        call("Emulation.setLocaleOverride", object().put("locale", locale));
        ObjectNode headers = object();
        headers.putObject("headers").put("Accept-Language", acceptLanguage);
        call("Network.setExtraHTTPHeaders", headers);
    }

    private void metrics(int height) {
        call("Emulation.setDeviceMetricsOverride", object().put("width", width).put("height", height)
                .put("deviceScaleFactor", 1).put("mobile", device.touch));
    }

    /**
     * Opens the address and waits until the page has loaded and its fonts are ready. An address that the server refuses (4xx)
     * shows its page; a fault of the server (5xx) or a page that breaks off fails at once.
     *
     * @param url the address
     */
    public void open(String url) {
        load(url);
        settle();
    }

    /**
     * Opens the address in a window of the given size and device, like {@link #setViewport} and then {@link #open(String)},
     * but does not wait until the page that is left has taken the new size.
     *
     * @param url the address
     * @param newWidth the width
     * @param newHeight the height
     * @param newDevice the device
     */
    public void open(String url, int newWidth, int newHeight, Device newDevice) {
        // before the device changes, as in load()
        evaluate(ASK_NO_MORE);
        emulate(newWidth, newHeight, newDevice);
        navigate(url);
        evaluate(FRAMES_OF_THE_VIEWPORT.formatted(1, newDevice.touch, newWidth));
        settle();
    }

    private void load(String url) {
        evaluate(ASK_NO_MORE);
        navigate(url);
    }

    private void navigate(String url) {
        CompletableFuture<JsonNode> loaded = nextLoad(SERVER_FAULT);
        call("Page.navigate", object().put("url", url));
        await(loaded, stuck);
    }

    /**
     * Runs the script in the page and returns its value, awaiting a promise; a script that throws fails.
     *
     * @param script the script
     * @return the value
     * @throws IllegalStateException when the script throws
     */
    public JsonNode evaluate(String script) {
        JsonNode answer = call("Runtime.evaluate", object().put("expression", script).put("awaitPromise", true)
                .put("returnByValue", true));
        if (answer.has("exceptionDetails")) {
            throw new IllegalStateException("the script failed: " + answer.get("exceptionDetails"));
        }
        return answer.path("result").path("value");
    }

    /**
     * Runs a script that makes the page load another one (a form that is sent) and waits for that page. An answer with an
     * HTTP error (4xx or 5xx) or a page that breaks off fails at once.
     *
     * @param script the script
     */
    public void submit(String script) {
        CompletableFuture<JsonNode> loaded = nextLoad(REFUSAL);
        evaluate(script);
        await(loaded, stuck);
        settle();
    }

    /** A key that a test presses, with the code the browser knows it by. */
    public enum Key {
        /** The arrow down key. */
        ARROW_DOWN("ArrowDown", 40, ""),
        /** The arrow up key. */
        ARROW_UP("ArrowUp", 38, ""),
        /** The arrow right key. */
        ARROW_RIGHT("ArrowRight", 39, ""),
        /** The Tab key. */
        TAB("Tab", 9, ""),
        /** The Escape key. */
        ESCAPE("Escape", 27, ""),
        /** The Enter key. */
        ENTER("Enter", 13, "\r"),
        /** The space bar. */
        SPACE("Space", 32, " ");

        private final String text;
        private final int code;
        /** The character that the key writes; empty for a key that writes none. */
        private final String written;

        Key(String text, int code, String written) {
            this.text = text;
            this.code = code;
            this.written = written;
        }
    }

    /**
     * Presses and releases a key as a person does: the focused element of the page gets it with its default action.
     *
     * @param key the key
     */
    public void press(Key key) {
        for (String type : List.of(key.written.isEmpty() ? "rawKeyDown" : "keyDown", "keyUp")) {
            ObjectNode event = object().put("type", type).put("key", key == Key.SPACE ? key.written : key.text)
                    .put("code", key.text).put("windowsVirtualKeyCode", key.code).put("nativeVirtualKeyCode", key.code);
            if ("keyDown".equals(type)) {
                event.put("text", key.written);
            }
            call("Input.dispatchKeyEvent", event);
        }
        settle();
    }

    /**
     * Writes text into the focused input as a person does with the keys.
     *
     * @param text the text
     */
    public void type(String text) {
        call("Input.insertText", object().put("text", text));
        settle();
    }

    /**
     * Rests the pointer on the point of the window.
     *
     * @param x the distance from the left
     * @param y the distance from the top
     */
    public void hover(double x, double y) {
        call("Input.dispatchMouseEvent", object().put("type", "mouseMoved").put("x", x).put("y", y));
        settle();
    }

    /**
     * Presses the left button at one point of the window, goes with it to the other and lets it go there.
     *
     * @param fromX where it is pressed, from the left
     * @param fromY where it is pressed, from the top
     * @param toX where it is let go, from the left
     * @param toY where it is let go, from the top
     */
    public void drag(double fromX, double fromY, double toX, double toY) {
        ObjectNode button = object().put("button", "left").put("clickCount", 1);
        call("Input.dispatchMouseEvent", button.deepCopy().put("type", "mousePressed").put("x", fromX).put("y", fromY));
        for (int step = 1; step <= 4; step++) {
            call("Input.dispatchMouseEvent", button.deepCopy().put("type", "mouseMoved").put("buttons", 1)
                    .put("x", fromX + (toX - fromX) * step / 4).put("y", fromY + (toY - fromY) * step / 4));
        }
        call("Input.dispatchMouseEvent", button.deepCopy().put("type", "mouseReleased").put("x", toX).put("y", toY));
        settle();
    }

    /**
     * Presses the one thing of the page that a screen reader finds by this role and an accepted name, with the pointer at its
     * middle; waits for it to be there.
     *
     * @param role the accessibility role
     * @param name accepts the accessible name
     */
    public void tap(String role, Predicate<String> name) {
        ObjectNode node = object().put("backendNodeId", one(role, name));
        call("DOM.scrollIntoViewIfNeeded", node);
        settle();
        JsonNode quad = call("DOM.getContentQuads", node).path("quads").path(0);
        double x = (quad.path(0).asDouble() + quad.path(4).asDouble()) / 2;
        double y = (quad.path(1).asDouble() + quad.path(5).asDouble()) / 2;
        ObjectNode button = object().put("button", "left").put("clickCount", 1).put("x", x).put("y", y);
        call("Input.dispatchMouseEvent", button.deepCopy().put("type", "mousePressed"));
        call("Input.dispatchMouseEvent", button.deepCopy().put("type", "mouseReleased"));
        settle();
    }

    /**
     * Gives the focus to the thing that {@link #tap} finds.
     *
     * @param role the accessibility role
     * @param name accepts the accessible name
     */
    public void focus(String role, Predicate<String> name) {
        call("DOM.focus", object().put("backendNodeId", one(role, name)));
        settle();
    }

    /**
     * Goes with the Tab key to the thing that {@link #tap} finds, as a person without a pointer does.
     *
     * @param role the accessibility role
     * @param name accepts the accessible name
     */
    public void tabTo(String role, Predicate<String> name) {
        int wanted = one(role, name);
        // more stops than any page has: a thing that the key never reaches fails here
        for (int stop = 0; stop < 300; stop++) {
            press(Key.TAB);
            if (focused() == wanted) {
                return;
            }
        }
        throw new IllegalStateException("the Tab key does not reach the " + role + " at " + evaluate("location.href").asString());
    }

    /**
     * The accessible names of everything of this role that the page shows.
     *
     * @param role the accessibility role
     * @return the names
     */
    public List<String> names(String role) {
        return shown(role).map(node -> node.path("name").path("value").asString("")).toList();
    }

    private int focused() {
        String element = call("Runtime.evaluate", object().put("expression", "document.activeElement"))
                .path("result").path("objectId").asString();
        return call("DOM.describeNode", object().put("objectId", element)).path("node").path("backendNodeId").asInt();
    }

    private int one(String role, Predicate<String> name) {
        AtomicReference<List<Integer>> found = new AtomicReference<>(List.of());
        try {
            boolean alone = Awaiting.within(() -> {
                found.set(shown(role).filter(node -> name.test(node.path("name").path("value").asString("")))
                        .map(node -> node.path("backendDOMNodeId").asInt()).toList());
                return found.get().size() == 1;
            }, stuck);
            if (!alone) {
                throw new IllegalStateException("not one " + role + " of that name at " + evaluate("location.href").asString()
                        + " but " + found.get().size() + "; the page has " + names(role));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while looking for a " + role, e);
        }
        return found.get().getFirst();
    }

    private Stream<JsonNode> shown(String role) {
        int document = call("DOM.getDocument", object().put("depth", 0)).path("root").path("backendNodeId").asInt();
        return call("Accessibility.queryAXTree", object().put("backendNodeId", document).put("role", role)).path("nodes")
                .valueStream().filter(node -> !node.path("ignored").asBoolean());
    }

    /**
     * Waits until the script {@code condition} is true in the page.
     *
     * @param condition the script
     * @throws IllegalStateException when it does not become true in time
     */
    public void until(String condition) {
        until(condition, stuck);
    }

    /**
     * Waits at most {@code bound} until the script {@code condition} is true in the page. The failure tells what the browser saw
     * go wrong, so a page whose script failed or did not load is told apart from one that was slow.
     */
    void until(String condition, Duration bound) {
        try {
            if (!Awaiting.within(() -> evaluate("Boolean(" + condition + ")").asBoolean(), bound)) {
                throw new IllegalStateException("did not come within " + bound + ": " + condition + " at "
                        + evaluate("location.href").asString() + ": "
                        + evaluate("document.body.innerText").asString() + "; console errors: " + consoleErrors()
                        + "; uncaught exceptions: " + runtimeExceptions() + "; content security policy: " + cspViolations());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for " + condition, e);
        }
    }

    /** Waits for the fonts and two frames, so that the layout and the scripts of the page have run. */
    public void settle() {
        evaluate("document.fonts.ready.then(() => new Promise((done) => requestAnimationFrame(() => "
                + "requestAnimationFrame(() => done(true)))))");
    }

    /**
     * Waits until no request of a script of the page is under way and the page has drawn what the last one brought. A page may
     * read itself again after it has loaded, as a list does for the rows of its window, and a press may wait for the server.
     */
    public void settleRequests() {
        try {
            do {
                awaitNoRequest();
                settle();
            } while (!requests.isEmpty());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while the requests of the page ran", e);
        }
    }

    /** Waits for the end of the last request, which {@link #requestsEnd} tells of. */
    private void awaitNoRequest() throws InterruptedException {
        long end = System.nanoTime() + stuck.toNanos();
        synchronized (requests) {
            while (!requests.isEmpty()) {
                long left = end - System.nanoTime();
                if (left <= 0) {
                    throw new IllegalStateException("requests still under way after " + stuck + ": " + requests.values());
                }
                TimeUnit.NANOSECONDS.timedWait(requests, left);
            }
        }
    }

    private void requestsEnd(Runnable ends) {
        synchronized (requests) {
            ends.run();
            requests.notifyAll();
        }
    }

    /**
     * The number of requests that scripts of the page have started since the browser opened it. When it is the same before and
     * after a press and the frames that draw it, there is no answer to wait for ({@link #settleRequests}).
     *
     * @return the number, which only grows
     */
    public long scriptRequests() {
        return scriptRequests.get();
    }

    /**
     * Plays the animations and transitions of the page this many times as fast, in this document and the later ones. They still
     * run to their end, so what a page shows after them is the same.
     *
     * @param rate the speed; 1 is the one of a person's browser
     */
    public void animationSpeed(double rate) {
        call("Animation.enable", object());
        call("Animation.setPlaybackRate", object().put("playbackRate", rate));
    }

    /**
     * Runs the script in every document that the page loads from now on, before the scripts of the document.
     *
     * @param script the script
     */
    public void onNewDocuments(String script) {
        call("Page.addScriptToEvaluateOnNewDocument", object().put("source", script));
    }

    /**
     * The size of the text that the person has set for the browser; 16 is what a browser starts with.
     *
     * @param pixels the size in pixels
     */
    public void textSize(int pixels) {
        ObjectNode sizes = object();
        sizes.putObject("fontSizes").put("standard", pixels);
        call("Page.setFontSizes", sizes);
    }

    /**
     * Takes the network of the page away, or gives it back.
     *
     * @param offline whether the network is away
     */
    public void offline(boolean offline) {
        call("Network.emulateNetworkConditions", object().put("offline", offline).put("latency", 0)
                .put("downloadThroughput", -1).put("uploadThroughput", -1));
    }

    /** Lets the pages of this context read and write the clipboard, as a person who allows it; a headless browser asks nobody. */
    public void allowClipboard() {
        ObjectNode grant = object();
        grant.putArray("permissions").add("clipboardReadWrite").add("clipboardSanitizedWrite");
        if (storage != null) {
            grant.put("browserContextId", storage);
        }
        browser.channel().call("Browser.grantPermissions", grant);
    }

    /**
     * Gives this page, and no other, a virtual authenticator for passkeys like the one that a device has built in: CTAP2 over
     * the internal transport, which keeps resident keys and verifies its user, who is present and verified whenever it is asked.
     * {@code navigator.credentials} of the page then answers without a person, also after the page has gone to another address.
     * A page has at most one such authenticator at a time. Passkeys need a secure context with a host name, such as
     * {@code http://localhost}: a browser refuses them for an IP address.
     *
     * @return the id of the authenticator ({@link #removeVirtualAuthenticator})
     * @throws IllegalStateException when the browser refuses, such as for a second authenticator of the page
     */
    public String addVirtualAuthenticator() {
        call("WebAuthn.enable", object());
        ObjectNode parameters = object();
        parameters.putObject("options").put("protocol", "ctap2").put("transport", "internal").put("hasResidentKey", true)
                .put("hasUserVerification", true).put("isUserVerified", true).put("automaticPresenceSimulation", true);
        return call("WebAuthn.addVirtualAuthenticator", parameters).path("authenticatorId").asString();
    }

    /**
     * Takes an authenticator of this page away, with the credentials it keeps.
     *
     * @param id what {@link #addVirtualAuthenticator} answered
     * @throws IllegalStateException when the page has no authenticator of that id
     */
    public void removeVirtualAuthenticator(String id) {
        call("WebAuthn.removeVirtualAuthenticator", object().put("authenticatorId", id));
    }

    /**
     * Takes away every cookie that this page has, also those that scripts cannot read. A page of {@link #page} has cookies of its
     * own, so those of the other pages stay.
     */
    public void clearCookies() {
        // the command takes the cookies of the storage of the page it is sent to, not those of the whole browser
        call("Network.clearBrowserCookies", object());
    }

    /** Flushes pending microtasks, macrotasks (including CSP3 violation events), and DevTools log notifications. */
    public void flushEvents() {
        evaluate("new Promise((resolve) => setTimeout(() => requestAnimationFrame(() => setTimeout(() => resolve(true), 0)), 0))");
    }

    /**
     * The Content Security Policy violations recorded since startup or the last {@link #clearObservedErrors()}.
     *
     * @return the violations
     */
    public List<String> cspViolations() {
        flushEvents();
        List<String> combined = new ArrayList<>();
        JsonNode pageEvents = evaluate("Array.isArray(window.%1$s) ? window.%1$s : []".formatted(browser.pages().violationsGlobal()));
        if (pageEvents.isArray()) {
            for (JsonNode item : pageEvents) {
                combined.add("dom: " + item.asString());
            }
        }
        for (String entry : cspLogViolations) {
            combined.add("cdp: " + entry);
        }
        return List.copyOf(combined);
    }

    /**
     * The browser log and console errors recorded since startup or the last {@link #clearObservedErrors()}.
     *
     * @return the errors
     */
    public List<String> consoleErrors() {
        flushEvents();
        return List.copyOf(logErrors);
    }

    /**
     * The uncaught JavaScript exceptions recorded since startup or the last {@link #clearObservedErrors()}.
     *
     * @return the exceptions
     */
    public List<String> runtimeExceptions() {
        flushEvents();
        return List.copyOf(runtimeExceptions);
    }

    /** Clears all collected CSP violations, console/log errors, and runtime exceptions. */
    public void clearObservedErrors() {
        flushEvents();
        logErrors.clear();
        runtimeExceptions.clear();
        cspLogViolations.clear();
        evaluate("(() => { if (Array.isArray(window.%1$s)) { window.%1$s.length = 0; } return true; })()".formatted(browser.pages().violationsGlobal()));
    }

    private void recordObservedEvent(String method, JsonNode params) {
        if ("Log.entryAdded".equals(method)) {
            JsonNode entry = params.path("entry");
            String level = entry.path("level").asString("");
            String source = entry.path("source").asString("");
            String entryText = entry.path("text").asString("");
            if ("security".equalsIgnoreCase(source) || entryText.contains("Content Security Policy")) {
                cspLogViolations.add(source + ": " + entryText);
            }
            if ("error".equalsIgnoreCase(level)) {
                logErrors.add(source + ": " + entryText);
            }
        } else if ("Runtime.exceptionThrown".equals(method)) {
            JsonNode details = params.path("exceptionDetails");
            String desc = details.path("exception").path("description").asString("");
            String text = desc.isBlank() ? details.path("text").asString("uncaught exception") : desc;
            runtimeExceptions.add(text);
        } else if ("Runtime.consoleAPICalled".equals(method) && "error".equals(params.path("type").asString(""))) {
            List<String> parts = new ArrayList<>();
            JsonNode args = params.path("args");
            if (args.isArray()) {
                for (JsonNode arg : args) {
                    if (arg.has("value") && !arg.get("value").isNull()) {
                        parts.add(arg.get("value").asString());
                    } else if (arg.has("description")) {
                        parts.add(arg.get("description").asString());
                    }
                }
            }
            logErrors.add("console.error: " + String.join(" ", parts));
        }
    }

    /** A request of a script: its address, and the loader of the document that sent it. */
    private record ScriptRequest(String address, String loader) {
    }

    private static ObjectNode object() {
        return JSON.createObjectNode();
    }

    /**
     * Completes when the next document of the page has loaded, or fails as soon as it is answered with the status {@code failsFrom}
     * or a higher one, or cannot be read to its end (the browser may then never tell of its load).
     */
    private CompletableFuture<JsonNode> nextLoad(int failsFrom) {
        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        failingStatus = failsFrom;
        awaitedLoader = "";
        events.put(LIFECYCLE, future);
        return future;
    }

    /** Follows the document that is waited for from its request to its load, its refusal or its end; nothing else is looked at. */
    private void followDocument(String method, JsonNode params) {
        String loader = params.path("loaderId").asString("");
        switch (method) {
            case "Network.requestWillBeSent" -> {
                if ("Document".equals(params.path("type").asString("")) && pageFrame.equals(params.path("frameId").asString(""))) {
                    documentUrl = params.path("request").path("url").asString("");
                    awaitedLoader = loader;
                    // the requests of the document that is left may never be told to have ended
                    requestsEnd(requests::clear);
                } else if (List.of("XHR", "Fetch").contains(params.path("type").asString(""))) {
                    scriptRequests.incrementAndGet();
                    requests.put(params.path("requestId").asString(""),
                            new ScriptRequest(params.path("request").path("url").asString(""), loader));
                }
            }
            case "Page.frameNavigated" -> {
                JsonNode frame = params.path("frame");
                if (pageFrame.equals(frame.path("id").asString(""))) {
                    // what the document that is left asked for while the new one was on its way may never be told to have ended
                    requestsEnd(() -> requests.values()
                            .removeIf(request -> !request.loader().equals(frame.path("loaderId").asString(""))));
                }
                complete(method, params);
            }
            case "Network.loadingFinished" -> requestsEnd(() -> requests.remove(params.path("requestId").asString("")));
            case "Network.responseReceived" -> {
                int status = params.path("response").path("status").asInt();
                if (isAwaited(params.path("requestId").asString("")) && status >= failingStatus) {
                    failLoad("HTTP " + status + " for " + documentUrl);
                }
            }
            case "Network.loadingFailed" -> {
                requestsEnd(() -> requests.remove(params.path("requestId").asString("")));
                if (isAwaited(params.path("requestId").asString("")) && !params.path("canceled").asBoolean(false)) {
                    failLoad(params.path("errorText").asString("") + " for " + documentUrl);
                }
            }
            case LIFECYCLE -> {
                if (isAwaited(loader) && "load".equals(params.path("name").asString(""))) {
                    complete(LIFECYCLE, params);
                }
            }
            default -> complete(method, params);
        }
    }

    /** Whether the loader is that of the document waited for. The request of a document has the id of its loader. */
    private boolean isAwaited(String loader) {
        return !loader.isEmpty() && loader.equals(awaitedLoader);
    }

    private void failLoad(String reason) {
        CompletableFuture<JsonNode> waiting = events.remove(LIFECYCLE);
        if (waiting != null) {
            waiting.completeExceptionally(new IllegalStateException("the page did not load: " + reason));
        }
    }

    private void complete(String event, JsonNode params) {
        CompletableFuture<JsonNode> waiting = events.remove(event);
        if (waiting != null) {
            waiting.complete(params);
        }
    }

    private JsonNode call(String method, ObjectNode parameters) {
        return channel.call(method, parameters);
    }

    /** The page tells nothing any more: whoever waits for one of its events gets the reason. */
    private void lose(IOException reason) {
        events.values().forEach(waiting -> waiting.completeExceptionally(reason));
        events.clear();
    }

    private void receive(String method, JsonNode parameters) {
        recordObservedEvent(method, parameters);
        followDocument(method, parameters);
    }

    private static JsonNode await(CompletableFuture<JsonNode> future, Duration stuck) {
        try {
            return future.get(stuck.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause().getMessage(), e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("no answer of the browser within " + stuck, e);
        }
    }

    /**
     * Closes this page with what it stored. The first page asks the browser to end and waits until {@link HeadlessBrowser#run}
     * has stopped its processes and removed its profile.
     */
    @Override
    public void close() throws ExecutionException, TimeoutException {
        try {
            if (storage == null) {
                browser.end(channel);
            } else {
                channel.close();
                browser.channel().call("Target.disposeBrowserContext", object().put("browserContextId", storage));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while the browser ended", e);
        }
    }

    /** The browser of the pages: its process and the thread that keeps it, the port it listens on and the channel to it. */
    private record Running(BrowserSettings settings, PageSettings pages, Future<@Nullable Void> process, Thread keeper, HttpClient http,
            int port, Channel channel) {

        /** Ends the browser, also when its first page does not close; one that cannot be asked to end is stopped. */
        private void end(Channel firstPage) throws InterruptedException, ExecutionException, TimeoutException {
            boolean asked = false;
            try {
                // a browser that has ended by itself tells why
                if (process.isDone()) {
                    process.get();
                }
                try {
                    firstPage.close();
                } finally {
                    channel.send(object().put("id", 0).put("method", "Browser.close"));
                    asked = true;
                }
            } finally {
                try {
                    if (asked) {
                        process.get(settings.stuck().toNanos(), TimeUnit.NANOSECONDS);
                    }
                } finally {
                    try {
                        // Nothing for a keeper that is done. One that is interrupted stops the processes and removes the profile.
                        process.cancel(true);
                        keeper.join(settings.stuck());
                    } finally {
                        // The browser has ended. close() would wait without a limit for a WebSocket that the JDK left open.
                        http.shutdownNow();
                    }
                }
            }
        }
    }

    /** A WebSocket to the browser or to one of its pages, and the calls on it that have no answer yet. */
    private record Channel(WebSocket socket, Map<Integer, CompletableFuture<JsonNode>> answers, AtomicInteger ids, Duration stuck) {

        private static Channel open(HttpClient http, URI address, Duration stuck, BiConsumer<String, JsonNode> events,
                Consumer<IOException> lost) throws InterruptedException, ExecutionException, TimeoutException {
            Map<Integer, CompletableFuture<JsonNode>> answers = new ConcurrentHashMap<>();
            WebSocket socket = http.newWebSocketBuilder().buildAsync(address, new Listener(answers, events, lost))
                    .get(stuck.toNanos(), TimeUnit.NANOSECONDS);
            return new Channel(socket, answers, new AtomicInteger(), stuck);
        }

        private JsonNode call(String method, ObjectNode parameters) {
            int id = ids.incrementAndGet();
            CompletableFuture<JsonNode> answer = new CompletableFuture<>();
            answers.put(id, answer);
            ObjectNode message = object().put("id", id).put("method", method);
            message.set("params", parameters);
            send(message);
            JsonNode reply = await(answer, stuck);
            if (reply.has("error")) {
                throw new IllegalStateException(method + " failed: " + reply.get("error"));
            }
            return reply.path("result");
        }

        private void send(ObjectNode message) {
            String text = JSON.writeValueAsString(message);
            // a WebSocket takes the next text only when the one before it is sent, and several pages open at once
            synchronized (answers) {
                socket.sendText(text, true).orTimeout(stuck.toNanos(), TimeUnit.NANOSECONDS).join();
            }
        }

        private void close() throws InterruptedException, ExecutionException, TimeoutException {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(stuck.toNanos(), TimeUnit.NANOSECONDS);
        }
    }

    /**
     * Collects the parts of each message and hands a whole one to the call that waits for it, or an event to {@code events}.
     * When the connection ends, the calls that wait fail at once with that reason, and {@code lost} hears of it.
     */
    private static final class Listener implements WebSocket.Listener {

        private final Map<Integer, CompletableFuture<JsonNode>> answers;
        private final BiConsumer<String, JsonNode> events;
        private final Consumer<IOException> lost;
        private final StringBuilder text = new StringBuilder();

        private Listener(Map<Integer, CompletableFuture<JsonNode>> answers, BiConsumer<String, JsonNode> events, Consumer<IOException> lost) {
            this.answers = answers;
            this.events = events;
            this.lost = lost;
        }

        @Override
        public @Nullable CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                JsonNode message = JSON.readTree(text.toString());
                text.setLength(0);
                if (message.has("id")) {
                    CompletableFuture<JsonNode> answer = answers.remove(message.get("id").asInt());
                    if (answer != null) {
                        answer.complete(message);
                    }
                } else {
                    events.accept(message.path("method").asString(""), message.path("params"));
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public @Nullable CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            end(new IOException("the browser closed the connection"));
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            end(new IOException("the browser closed the connection", error));
        }

        private void end(IOException reason) {
            answers.values().forEach(answer -> answer.completeExceptionally(reason));
            answers.clear();
            lost.accept(reason);
        }
    }
}
