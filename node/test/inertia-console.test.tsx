// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the console does beside its kept pages: it starts once, asks the server and tells what failed, shows a secret once,
// changes a tab by itself, follows a status, guards the requests of a passkey, and loads the code of its pages.
import { router } from "@inertiajs/react";
import { act, screen, waitFor } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, onTestFinished, test, vi } from "vitest";
import { columnStore } from "../src/core/columns.js";
import { t } from "../src/core/i18n.js";
import { rowStore } from "../src/core/rows.js";
import { themeStore } from "../src/core/theme.js";
import { askedNow, keepPage, keptPage } from "../src/inertia/page-cache.js";
import { pageCode, type Page } from "../src/inertia/page-code.js";
import { connectRequests } from "../src/inertia/requests.js";
import { current, type FirstPage, setRunning } from "../src/inertia/running.js";
import { guardedSend } from "../src/inertia/send.js";
import { startConsole } from "../src/inertia/start.js";
import { APP, closePage, full, heading, held, menuLink, openPage, sample, sampleOptions, told } from "./console-app.js";

veridgerKind("UNIT");

const realLocation = Object.getOwnPropertyDescriptor(globalThis, "location")!;

afterEach(() => {
  Object.defineProperty(globalThis, "location", realLocation);
  closePage();
});

// TODO-CASE a second console is refused while one runs, and a stopped one leaves nothing running
test("a second console is refused while one runs, and a stopped one leaves nothing running", async () => {
  await openPage("tasks");
  expect(() => startConsole(full(sample("tasks")) as unknown as FirstPage, sampleOptions())).toThrow("a console is already running");

  closePage();

  expect(() => current()).toThrow("the console has not been started");
});

// TODO-CASE the same page opened anew keeps the part of it that is open
test("the same page opened anew keeps the part of it that is open", async () => {
  const page = sample("tabbed");
  const { user, sent, answer, answered } = await openPage(page);
  await user.click(screen.getByRole("tab", { name: "Two" }));
  expect(location.hash).toBe("#two");
  answer(() => ({ page: { ...page, url: "/tabbed?page=2" } }));

  act(() => router.get("/tabbed", { page: 2 }, { preserveState: true }));
  await waitFor(() => expect(sent).toHaveLength(1));
  await answered();

  await waitFor(() => expect(location.search).toBe("?page=2"));
  expect(location.hash).toBe("#two");
});

// TODO-CASE a value that the server shows once is taken out of the page and stays on the screen until it is forgotten
test("a value that the server shows once is taken out of the page and stays on the screen until it is forgotten", async () => {
  const { user, sent } = await openPage("secret");

  await screen.findByText("in the page: null");
  expect(screen.getByText("shown: abc")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Done" }));

  expect(screen.queryByText("shown: abc")).toBeNull();
  expect(sent).toHaveLength(0);
});

// TODO-CASE a tab whose data the page has is shown without asking the server
test("a tab whose data the page has is shown without asking the server", async () => {
  const { user, sent } = await openPage("tabbed");

  await user.click(screen.getByRole("button", { name: "Show b" }));

  await screen.findByText("open tab: b");
  expect(location.search).toBe("?tab=b");
  expect(sent).toHaveLength(0);
});

// TODO-CASE after a refusal the server is asked for the other tab
test("after a refusal the server is asked for the other tab", async () => {
  const { user, sent } = await openPage("tabbed", { props: { formErrorDetail: "Refused." } });

  await user.click(screen.getByRole("button", { name: "Show b" }));

  await waitFor(() => expect(sent.map((one) => one.url)).toEqual(["/tabbed?tab=b"]));
});

// TODO-CASE a page that cannot be loaded says so and keeps the page that was shown
test("a page that cannot be loaded says so and keeps the page that was shown", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, answer } = await openPage("files");
  onTestFinished(router.on("networkError", () => false));
  answer(() => Promise.reject(new Error("connection lost")));

  await user.click(menuLink("Tasks"));

  expect((await screen.findByRole("alert")).textContent).toContain(t("navigation.loadFailed"));
  expect(screen.getByRole("heading", { level: 1, name: "Files" })).toBeTruthy();
});

// TODO-CASE a screen reader is told of a page that is awaited, and the bar goes with the answer
test("a screen reader is told of a page that is awaited, and the bar goes with the answer", async () => {
  const { user, answer } = await openPage("tasks");
  const page = held();
  answer(() => page.reply);

  await user.click(menuLink("Files"));
  await waitFor(() => expect(document.getElementById("nprogress")).not.toBeNull());
  // the words for a screen reader have a timer of their own with the same wait as the bar, so they may come one render later
  await waitFor(() => expect(screen.queryByText(t("navigation.loading"))).not.toBeNull());

  page.release({ page: sample("files") });
  await waitFor(() => expect(document.getElementById("nprogress")).toBeNull());
  expect(screen.queryByText(t("navigation.loading"))).toBeNull();
});

// TODO-CASE a session that ended is told where a page was asked for, and what was shown, typed and the address stay
test("a session that ended is told where a page was asked for, and what was shown, typed and the address stay", async () => {
  const { user, answer } = await openPage("tasks");
  const search = screen.getByRole<HTMLInputElement>("textbox", { name: "Find in list" });
  await user.type(search, "abc");
  answer(() => ({ page: sample("signIn") }));

  await user.click(menuLink("Files"));

  expect((await screen.findByRole("alert")).textContent).toContain(t("navigation.sessionExpired"));
  expect(search.isConnected).toBe(true);
  expect(search.value).toBe("abc");
  expect(location.pathname).toBe("/tasks");
});

// TODO-CASE a write that ends does not let a page be left while another write is on its way
test("a write that ends does not let a page be left while another write is on its way", () => {
  const options = sampleOptions();
  setRunning({
    options,
    stores: { theme: themeStore("sample.theme"), columns: columnStore("sample.columns"), rows: rowStore("sample.rows", options.rows) },
  });
  const stop = connectRequests({ component: "tasks", props: { app: APP, errors: {} } });
  const tell = (name: string, visit: object) => document.dispatchEvent(new CustomEvent(`inertia:${name}`, { cancelable: true, detail: { visit } }));
  const leaving = () => !tell("before", { method: "get", url: new URL(location.href) });
  try {
    tell("start", { method: "post" });
    tell("start", { method: "post" });
    tell("finish", { method: "post" });
    expect(leaving()).toBe(true);
    tell("finish", { method: "post" });
    expect(leaving()).toBe(false);
  } finally {
    stop();
    setRunning(null);
  }
});

/** Keeps a page that nothing else asks for, and tells whether it is still there. */
const keepOne = () => keepPage({ component: "notes", url: "/kept-beside", props: { app: APP } }, askedNow());
const stillKept = () => keptPage("/kept-beside") !== undefined;

// TODO-CASE a request of a ceremony carries the token, and the kept pages are forgotten before it and after it, also when it fails
test("a request of a ceremony carries the token, and the kept pages are forgotten before it and after it, also when it fails", async () => {
  await openPage("tasks", { app: { csrf: "token" } });
  let keptMeanwhile = false;
  const sent = vi.spyOn(globalThis, "fetch").mockImplementation(async () => {
    expect(stillKept()).toBe(false);
    keepOne();
    keptMeanwhile = stillKept();
    throw new Error("connection lost");
  });
  keepOne();

  await expect(guardedSend({ signingIn: false })("/reauth/verify", { method: "POST" })).rejects.toThrow("connection lost");

  expect(new Headers(sent.mock.calls[0]![1]!.headers).get("X-CSRF-TOKEN")).toBe("token");
  expect(keptMeanwhile).toBe(true);
  expect(stillKept()).toBe(false);
});

// TODO-CASE a 401 of a ceremony ends the session, except while signing in, where the passkey is not the right one (%s)
test.each([true, false])("a 401 of a ceremony ends the session, except while signing in, where the passkey is not the right one (%s)", async (signingIn) => {
  await openPage("tasks");
  vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("", { status: 401 }));

  expect((await guardedSend({ signingIn })("/reauth/verify", { method: "POST" })).status).toBe(401);

  expect(told.ended).toBe(signingIn ? 0 : 1);
});

// TODO-CASE nothing of a ceremony is sent from a page that has not been checked
test("nothing of a ceremony is sent from a page that has not been checked", async () => {
  const { answer } = await openPage("tasks");
  answer(() => held().reply);
  const sent = vi.spyOn(globalThis, "fetch");
  await act(async () => {
    const event = new Event("pageshow");
    Object.defineProperty(event, "persisted", { value: true });
    window.dispatchEvent(event);
  });

  await expect(guardedSend({ signingIn: false })("/reauth/verify", { method: "POST" })).rejects.toThrow("the page has not been checked");

  expect(sent).not.toHaveBeenCalled();
});

const RESTARTING = "restarting";
const unread = (status: number) => `failed ${status}`;

/** The waits that the page asked for before its next question, and the question itself, which the test sends. */
function polls() {
  const waits: number[] = [];
  let next: (() => Promise<unknown>) | null = null;
  // every other timer of the page runs as it does; this is read to hand them on, no wait of the test
  const real = (Reflect.get(window, "setTimeout") as typeof window.setTimeout).bind(window);
  vi.spyOn(window, "setTimeout").mockImplementation(((handler: TimerHandler, delay?: number, ...args: unknown[]) => {
    if (typeof handler === "function" && handler.name === "poll") {
      waits.push(delay ?? 0);
      next = handler as () => Promise<unknown>;
      return -1;
    }
    return real(handler, delay, ...args);
  }) as typeof window.setTimeout);
  return {
    waits,
    ask: () => act(async () => void (await next!())),
    /** The question by itself, for one whose answer the test holds while something else happens. */
    run: () => next!(),
  };
}

/** Takes the place of `location` so that a reload is seen and does nothing; called after the page is open. */
function watchReload() {
  const reload = vi.fn();
  const present = window.location;
  Object.defineProperty(globalThis, "location", {
    configurable: true,
    value: { href: present.href, origin: present.origin, pathname: present.pathname, search: present.search, hash: present.hash, toString: () => present.href, reload },
  });
  return reload;
}

const replied = (status: number, body: string) => () => Promise.resolve(new Response(body, { status }));
const good = replied(200, JSON.stringify({ state: "WORKING", currentVersion: "1" }));

// TODO-CASE a 5xx answer is told as a restart of the server and a changed state loads the page again
test("a 5xx answer is told as a restart of the server and a changed state loads the page again", async () => {
  const timer = polls();
  const fetched = vi.spyOn(globalThis, "fetch");
  await openPage("update");
  const reload = watchReload();

  fetched.mockImplementationOnce(replied(503, "{}"));
  await timer.ask();
  expect(screen.getByText(RESTARTING)).toBeTruthy();
  expect(reload).not.toHaveBeenCalled();

  fetched.mockImplementationOnce(replied(200, JSON.stringify({ state: "DONE", currentVersion: "1" })));
  await timer.ask();
  expect(reload).toHaveBeenCalledTimes(1);
  expect(fetched).toHaveBeenCalledTimes(2);
});

// TODO-CASE an expired sign-in ends the questions and loads the page again (%s)
test.each([401, 403])("an expired sign-in ends the questions and loads the page again (%s)", async (status) => {
  const timer = polls();
  const fetched = vi.spyOn(globalThis, "fetch").mockImplementation(replied(status, "{}"));
  await openPage("update");
  const reload = watchReload();

  await timer.ask();

  expect(reload).toHaveBeenCalledTimes(1);
  expect(fetched).toHaveBeenCalledTimes(1);
  expect(timer.waits).toEqual([2000]);
});

// TODO-CASE every refused or unreadable answer is asked again less often and told, and a good answer brings the pace and the text back (%s %s)
test.each<[number, string, string]>([
  [400, "{}", unread(400)],
  [404, "{}", unread(404)],
  [429, "{}", unread(429)],
  [500, "{}", RESTARTING],
  [200, '<html lang="en"></html>', unread(200)],
  [200, "{}", unread(200)],
  [200, "null", unread(200)],
])("every refused or unreadable answer is asked again less often and told, and a good answer brings the pace and the text back (%s %s)", async (status, body, said) => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const timer = polls();
  const fetched = vi.spyOn(globalThis, "fetch");
  await openPage("update");
  const reload = watchReload();
  const refused = replied(status, body);

  for (let asked = 1; asked <= 5; asked++) {
    fetched.mockImplementationOnce(refused);
    await timer.ask();
    expect(screen.queryByText(said), `answer ${asked}`).not.toBeNull();
  }
  fetched.mockImplementationOnce(good);
  await timer.ask();
  expect(screen.queryByText("working")).not.toBeNull();
  fetched.mockImplementationOnce(refused);
  await timer.ask();
  expect(screen.queryByText(said)).not.toBeNull();

  expect(timer.waits).toEqual([2000, 2000, 4000, 8000, 15000, 15000, 2000, 2000]);
  expect(reload).not.toHaveBeenCalled();
});

// TODO-CASE the questions end with their page: the page that replaces it asks for no state
test("the questions end with their page: the page that replaces it asks for no state", async () => {
  const timer = polls();
  const fetched = vi.spyOn(globalThis, "fetch").mockImplementation(good);
  const { answer } = await openPage("update");
  await timer.ask();
  expect(fetched).toHaveBeenCalledTimes(1);
  const signal = fetched.mock.calls[0]![1]!.signal!;
  answer(() => ({ page: sample("notes") }));

  await act(async () => router.visit("/notes"));
  await heading("Notes");

  expect(signal.aborted).toBe(true);
  await timer.ask();
  expect(timer.waits).toHaveLength(2);
});

// TODO-CASE an answer about the status that comes after its page was left loads nothing anew
test("an answer about the status that comes after its page was left loads nothing anew", async () => {
  const timer = polls();
  let reply!: (response: Response) => void;
  vi.spyOn(globalThis, "fetch").mockImplementation(() => new Promise((resolve) => (reply = resolve)));
  const { answer } = await openPage("update");
  const asked = timer.run();
  answer(() => ({ page: sample("notes") }));
  await act(async () => router.visit("/notes"));
  await heading("Notes");
  const reload = watchReload();

  await act(async () => {
    reply(new Response(JSON.stringify({ state: "DONE", currentVersion: "1" }), { status: 200 }));
    await asked;
  });

  expect(reload).not.toHaveBeenCalled();
});

const part = () => (() => null) as Page;
const layout = ({ children }: { children?: unknown }) => children as null;

// TODO-CASE the page of a device comes from its folder or from the shared one, and gets the frame of the console
test("the page of a device comes from its folder or from the shared one, and gets the frame of the console", async () => {
  const shared = part();
  const phone = part();
  const code = pageCode({ "./pages/shared/a.tsx": async () => ({ default: shared }), "./pages/phone/a.tsx": async () => ({ default: phone }) }, { layout });

  expect(code.isLoaded("a", "phone")).toBe(false);
  expect(await code.load("a", "phone")).toBe(phone);
  expect(await code.load("a", "desktop")).toBe(shared);
  expect(shared.layout).toBe(layout);
  expect(code.isLoaded("a", "phone")).toBe(true);
  expect(code.names("phone")).toEqual(["a"]);
  await expect(code.load("b", "desktop")).rejects.toThrow('there is no page "b" for the device "desktop"');
});

// TODO-CASE a page whose code is gone loads the document anew, once for an address
test("a page whose code is gone loads the document anew, once for an address", async () => {
  await openPage("tasks");
  vi.spyOn(console, "error").mockImplementation(() => {});
  const go = vi.fn();
  const code = pageCode({ "./shared/gone.tsx": () => Promise.reject(new Error("the file is not there")) }, { layout, go });

  void code.open("gone", "desktop", "/gone");
  await vi.waitFor(() => expect(go).toHaveBeenCalledWith("/gone"));

  // the document that was loaded anew
  code.forget();
  await expect(code.open("gone", "desktop", "/gone")).rejects.toThrow("the file is not there");
  expect(go).toHaveBeenCalledTimes(1);
});

// TODO-CASE where the browser blocks its storage, a document loads itself anew at most once, and never for its first page
test("where the browser blocks its storage, a document loads itself anew at most once, and never for its first page", async () => {
  await openPage("tasks");
  const blocked = () => {
    throw new Error("the storage is blocked");
  };
  vi.spyOn(Storage.prototype, "getItem").mockImplementation(blocked);
  vi.spyOn(Storage.prototype, "setItem").mockImplementation(blocked);
  vi.spyOn(console, "error").mockImplementation(() => {});
  const go = vi.fn();
  const code = pageCode(
    { "./shared/here.tsx": async () => ({ default: part() }), "./shared/gone.tsx": () => Promise.reject(new Error("the file is not there")) },
    { layout, go },
  );
  const gone = () => code.open("gone", "desktop", "/gone");

  await expect(gone()).rejects.toThrow("the file is not there");
  expect(go).not.toHaveBeenCalled();

  await code.open("here", "desktop", "/here");
  void gone();
  await vi.waitFor(() => expect(go).toHaveBeenCalledTimes(1));
  await expect(gone()).rejects.toThrow("the file is not there");
  expect(go).toHaveBeenCalledTimes(1);
});
