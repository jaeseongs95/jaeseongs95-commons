// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What a page that was kept, or brought back by the browser, promises: it is on the screen at once, nothing is written from it
// before the server has answered for it, and no answer of one page is shown as another.
import { router } from "@inertiajs/react";
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, onTestFinished, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { isOld, SLOW_MS } from "../src/core/page-state.js";
import { ask } from "../src/inertia/ask.js";
import { askedNow, forgetPages, keepPage, keptPage } from "../src/inertia/page-cache.js";
import { CHECK_LIMIT_MS, saysTheSame } from "../src/inertia/page-visits.js";
import { postOnce } from "../src/inertia/requests.js";
import { current } from "../src/inertia/running.js";
import { standIn } from "../src/testing/idb.js";
import {
  APP,
  type App,
  closePage,
  dialog,
  heading,
  held,
  KEPT,
  MAX_AGE,
  menuLink,
  type Opened,
  openPage,
  type PageData,
  sample,
  told,
  withProps,
} from "./console-app.js";

veridgerKind("UNIT");

afterEach(() => {
  closePage();
  Reflect.deleteProperty(globalThis, "indexedDB");
});

/** A disk for the kept pages, which jsdom does not have. */
function withDisk() {
  const disk = standIn(["pages", "meta"]);
  Object.defineProperty(globalThis, "indexedDB", { configurable: true, value: disk });
  return disk;
}

const search = () => screen.getByRole<HTMLInputElement>("textbox", { name: "Find in list" });
/** The button that sends a form which stands on the page of the files. */
const save = () => screen.getByRole<HTMLButtonElement>("button", { name: "Save" });
/** What is locked takes no input: it is inert while the page is checked, and disabled once the check has failed. */
const locked = (element: Element = save()) => element.matches(":disabled") || element.closest("[inert]") !== null;

/** The tasks are on the screen, and the files and the tasks were both shown before, so both are kept. */
async function kept(): Promise<Opened & { attachments: PageData; tasks: PageData }> {
  const attachments = sample("files");
  const tasks = sample("tasks");
  const opened = await openPage(attachments);
  opened.answer(({ url }) => ({ page: url.startsWith("/tasks") ? tasks : url.startsWith("/notes") ? sample("notes") : attachments }));
  await opened.user.click(menuLink("Tasks"));
  await heading("Tasks");
  await opened.answered();
  await opened.user.click(menuLink("Files"));
  await heading("Files");
  await opened.answered();
  await waitFor(() => expect(locked()).toBe(false));
  await opened.user.click(menuLink("Tasks"));
  await heading("Tasks");
  await opened.answered();
  await waitFor(() => expect(isOld()).toBe(false));
  opened.sent.length = 0;
  return { ...opened, attachments, tasks };
}

const comeBack = () =>
  act(async () => {
    const event = new Event("pageshow");
    Object.defineProperty(event, "persisted", { value: true });
    window.dispatchEvent(event);
  });

// TODO-CASE a kept page is shown at once with what writes locked, without looking so, until the server has answered
test("a kept page is shown at once with what writes locked, without looking so, until the server has answered", async () => {
  const { user, sent, answer, attachments } = await kept();
  const check = held();
  answer(() => check.reply);

  await user.click(menuLink("Files"));

  await heading("Files");
  const button = save();
  expect(locked(button)).toBe(true);
  expect(button.matches(":disabled")).toBe(false);
  expect(menuLink("Tasks").closest("[inert]")).toBeNull();
  expect(postOnce("/projects/1", {})).toBe(false);

  await waitFor(() => expect(sent).toHaveLength(1));
  check.release({ page: attachments });
  await waitFor(() => expect(locked()).toBe(false));
  // an answer that says the same draws nothing anew
  expect(button.isConnected).toBe(true);
});

// TODO-CASE a filter works while its kept page is being checked
test("a filter works while its kept page is being checked", async () => {
  const { user, sent, answer, tasks } = await kept();
  await user.click(menuLink("Files"));
  await heading("Files");
  await waitFor(() => expect(locked()).toBe(false));
  answer(() => held().reply);
  await user.click(menuLink("Tasks"));
  await heading("Tasks");
  expect(isOld()).toBe(true);
  expect(locked(search())).toBe(false);
  const box = search();
  answer(({ url }) => ({ page: { ...tasks, url } }));
  sent.length = 0;

  await user.type(search(), "release{Enter}");

  await waitFor(() => expect(sent.some((one) => one.url.includes("q=release"))).toBe(true));
  await waitFor(() => expect(isOld()).toBe(false));
  // the page is not drawn anew under the person who works in it
  expect(box.isConnected).toBe(true);
});

// TODO-CASE a page that says something else in its answer is drawn anew
test("a page that says something else in its answer is drawn anew", async () => {
  const { user, answer, attachments } = await kept();
  const check = held();
  answer(() => check.reply);
  await user.click(menuLink("Files"));
  await heading("Files");
  const button = save();

  check.release({ page: withProps(attachments, { limit: 512 }) });

  await waitFor(() => expect(locked()).toBe(false));
  expect(button.isConnected).toBe(false);
});

// TODO-CASE a kept page whose code is not loaded is not shown before its answer
test("a kept page whose code is not loaded is not shown before its answer", async () => {
  const { user, sent, answer } = await kept();
  const page = held();
  answer(() => page.reply);
  current().options.code.forget();

  await user.click(menuLink("Files"));
  await waitFor(() => expect(sent).toHaveLength(1));

  expect(screen.getByRole("heading", { level: 1, name: "Tasks" })).toBeTruthy();
});

// TODO-CASE a link used right after that of a kept page wins, whenever the answers come
test("a link used right after that of a kept page wins, whenever the answers come", async () => {
  const { answer, answered, attachments } = await kept();
  const specs = sample("notes");
  const late = held();
  answer(({ url }) => (url.startsWith("/files") ? late.reply : { page: specs }));

  fireEvent.click(menuLink("Files"));
  fireEvent.click(menuLink("Notes"));
  await heading("Notes");
  late.release({ page: attachments });
  await answered();

  expect(screen.getByRole("heading", { level: 1, name: "Notes" })).toBeTruthy();
  expect(location.pathname).toBe("/notes");
});

// TODO-CASE the page of the way back is old: it is asked for again, and nothing is written from it
test("the page of the way back is old: it is asked for again, and nothing is written from it", async () => {
  const { user, sent, answer, attachments, tasks } = await kept();
  answer(() => ({ page: attachments }));
  await user.click(menuLink("Files"));
  await heading("Files");
  await waitFor(() => expect(locked()).toBe(false));
  answer(() => ({ page: tasks }));
  await user.click(menuLink("Tasks"));
  await heading("Tasks");
  await waitFor(() => expect(isOld()).toBe(false));
  const check = held();
  answer(() => check.reply);
  sent.length = 0;

  act(() => window.history.back());

  await heading("Files");
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0]!.headers["X-Sample-Check"]).toBe("1");
  expect(locked()).toBe(true);
  expect(postOnce("/projects/1", {})).toBe(false);

  check.release({ page: attachments });
  await waitFor(() => expect(locked()).toBe(false));
});

// TODO-CASE a page that the browser brings back whole is checked; one that cannot be checked says so, and can still sign out
test("a page that the browser brings back whole is checked; one that cannot be checked says so, and can still sign out", async () => {
  const attachments = sample("files");
  const { user, sent, answer } = await openPage(attachments);
  answer(() => Promise.reject(new Error("connection lost")));

  await comeBack();

  expect(await screen.findByText(t("navigation.failed"))).toBeTruthy();
  expect(save().matches(":disabled")).toBe(true);
  answer(() => ({ page: attachments }));
  await user.click(screen.getByRole("button", { name: t("navigation.retry") }));
  await waitFor(() => expect(locked()).toBe(false));
  expect(screen.queryByText(t("navigation.failed"))).toBeNull();

  answer(() => Promise.reject(new Error("connection lost")));
  await comeBack();
  await screen.findByText(t("navigation.failed"));
  sent.length = 0;
  await user.click(screen.getByRole("button", { name: t("nav.logout") }));
  await waitFor(() => expect(sent.map((one) => [one.method, one.url])).toEqual([["POST", "/logout"]]));
});

async function openedIssues() {
  const issues = sample("tasks");
  return { ...(await openPage(issues)), issues };
}

// TODO-CASE a check that never ends is given up after its time limit
test("a check that never ends is given up after its time limit", async () => {
  const { answer } = await openedIssues();
  answer(() => held().reply);
  vi.useFakeTimers();

  await comeBack();
  expect(screen.queryByText(t("navigation.failed"))).toBeNull();
  await act(() => vi.advanceTimersByTimeAsync(CHECK_LIMIT_MS));

  expect(screen.getByText(t("navigation.failed"))).toBeTruthy();
});

// TODO-CASE what an open dialog holds is locked while its page is old, and the dialog can still be closed
test("what an open dialog holds is locked while its page is old, and the dialog can still be closed", async () => {
  const page = sample("files");
  const { user, answer } = await openPage(page);
  await user.click(screen.getByRole("button", { name: "Change" }));
  const box = await dialog("Policy");
  const send = () => within(box).getByRole<HTMLButtonElement>("button", { name: "Save policy" });
  const close = () => within(box).getByRole<HTMLButtonElement>("button", { name: t("common.close") });
  answer(() => held().reply);

  await comeBack();

  expect(locked(send())).toBe(true);
  expect(send().matches(":disabled")).toBe(false);
  expect(locked(close())).toBe(false);

  answer(() => Promise.reject(new Error("connection lost")));
  await comeBack();
  await waitFor(() => expect(send().matches(":disabled")).toBe(true));
  expect(locked(close())).toBe(false);
});

/** What the server says about the policy of the sessions after another write or another reading. */
const newer = (page: PageData, more: Record<string, unknown> = {}) =>
  withProps(page, { shown: "newer", ...more });

// TODO-CASE a form reads the version that it was filled from anew only after %s changed the page
test.each<[string, Record<string, unknown>, boolean]>([
  ["a write that succeeded", {}, true],
  ["a write that was refused", { formErrorDetail: "not possible" }, false],
])("a form reads the version that it was filled from anew only after %s changed the page", async (_, more, anew) => {
  const page = sample("files");
  const { user, sent, answer, answered } = await openPage(page);
  await user.click(screen.getByRole("button", { name: "Change" }));
  const box = await dialog("Policy");

  answer(() => ({ page: newer(page, more) }));
  act(() => void postOnce("/projects/1", {}));
  await waitFor(() => expect(sent).toHaveLength(1));
  await answered();
  await user.click(within(box).getByRole("button", { name: "Save policy" }));

  await waitFor(() => expect(sent).toHaveLength(2));
  expect(sent[1]!.form.shown).toBe(anew ? "newer" : page.props.shown);
});

// TODO-CASE a form keeps the version that it was filled from when a reading brings a newer one
test("a form keeps the version that it was filled from when a reading brings a newer one", async () => {
  const page = sample("files");
  const { user, sent, answer, answered } = await openPage(page);
  await user.click(screen.getByRole("button", { name: "Change" }));
  const box = await dialog("Policy");

  answer(() => ({ page: newer(page) }));
  act(() => router.reload());
  await waitFor(() => expect(sent).toHaveLength(1));
  await answered();
  await user.click(within(box).getByRole("button", { name: "Save policy" }));

  await waitFor(() => expect(sent).toHaveLength(2));
  expect(sent[1]!.form.shown).toBe(page.props.shown);
});

// TODO-CASE when the session has ended, the old page and its menu leave the screen
test("when the session has ended, the old page and its menu leave the screen", async () => {
  const signIn = sample("signIn");
  const { answer } = await openedIssues();
  answer(() => ({ page: signIn }));

  await comeBack();

  expect(await screen.findByText(t("navigation.expired"))).toBeTruthy();
  expect(screen.queryByRole("navigation", { name: "menu" })).toBeNull();
  expect(screen.queryByRole("textbox", { name: "Find in list" })).toBeNull();
});

// TODO-CASE only what the server makes anew for every answer is left out when two answers are compared
test("only what the server makes anew for every answer is left out when two answers are compared", () => {
  expect(saysTheSame({ operationKey: "a", now: "1", rows: [1] }, { operationKey: "b", now: "2", rows: [1] })).toBe(true);
  expect(saysTheSame({ a: 1, b: 2 }, { b: 2, a: 1 })).toBe(true);
  expect(saysTheSame({ signingKeys: ["a"] }, { signingKeys: ["b"] })).toBe(false);
  expect(saysTheSame({ rows: [1] }, { rows: [2] })).toBe(false);
});

const answerOf = (url: string, component: string, info: Partial<App> = {}) => ({ component, url, props: { app: { ...APP, ...info } } });

// TODO-CASE an answer is kept only when the server allows it, and an error takes the kept page of its address away
test("an answer is kept only when the server allows it, and an error takes the kept page of its address away", async () => {
  await openPage("tasks");
  forgetPages();
  const keep = (component: string, info?: Partial<App>) => keepPage(answerOf("/kept-by-answer", component, info), askedNow());

  keep("tasks");
  expect(keptPage("/kept-by-answer")?.component).toBe("tasks");
  expect(keptPage("/kept-by-answer")?.props).not.toHaveProperty("app");
  keep("error");
  expect(keptPage("/kept-by-answer")).toBeUndefined();
  keep("tasks");
  keep("tasks", { keep: false });
  expect(keptPage("/kept-by-answer")).toBeUndefined();
  keep("tasks", { keep: undefined });
  expect(keptPage("/kept-by-answer")).toBeUndefined();
});

// TODO-CASE an answer that was asked for before the pages were forgotten is not kept
test("an answer that was asked for before the pages were forgotten is not kept", async () => {
  await openPage("tasks");
  const asked = askedNow();
  forgetPages();

  keepPage(answerOf("/asked-before", "tasks"), asked);

  expect(keptPage("/asked-before")).toBeUndefined();
});

// TODO-CASE a kept page older than a sign-in session can live is not shown
test("a kept page older than a sign-in session can live is not shown", async () => {
  await openPage("tasks");
  vi.useFakeTimers();
  forgetPages();
  keepPage(answerOf("/old", "tasks"), askedNow());
  expect(keptPage("/old"), "kept while it is young").toBeDefined();

  vi.advanceTimersByTime(MAX_AGE);

  expect(keptPage("/old")).toBeUndefined();
});

/** Keeps a page that nothing else asks for, and tells whether it is still there. */
const keepOne = () => keepPage(answerOf("/kept-beside", "tasks"), askedNow());
const stillKept = () => keptPage("/kept-beside") !== undefined;

// TODO-CASE a write empties the kept pages at its start and at its end, also when it failed
test("a write empties the kept pages at its start and at its end, also when it failed", async () => {
  const { sent, answer } = await openedIssues();
  let fail = (_: Error) => {};
  answer(() => new Promise((_, reject) => (fail = reject)));
  keepOne();

  act(() => void postOnce("/projects/1", {}));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(stillKept()).toBe(false);

  // what is asked for while the write is on its way is not right after it either
  keepOne();
  expect(stillKept()).toBe(true);
  await act(async () => fail(new Error("connection lost")));

  await waitFor(() => expect(stillKept()).toBe(false));
});

// TODO-CASE a message of another tab empties the kept pages
test("a message of another tab empties the kept pages", async () => {
  const listeners: (() => void)[] = [];
  const before = globalThis.BroadcastChannel;
  onTestFinished(() => void (globalThis.BroadcastChannel = before));
  vi.stubGlobal(
    "BroadcastChannel",
    class {
      addEventListener(_: string, listener: () => void) {
        listeners.push(listener);
      }
      postMessage() {}
      close() {}
    },
  );
  await openedIssues();
  keepOne();
  expect(stillKept()).toBe(true);

  listeners.at(-1)!();

  expect(stillKept()).toBe(false);
});

// TODO-CASE the token of a page that the history brought back is not sent
test("the token of a page that the history brought back is not sent", async () => {
  const tasks = sample("tasks");
  const files = sample("files");
  const { user, sent, answer, answered } = await openPage(tasks, { app: { csrf: "first" } });
  const body = {
    errors: {},
    version: "test",
    clearHistory: false,
    encryptHistory: false,
    ...files,
    props: { errors: {}, ...files.props, app: { ...APP, csrf: "second" } },
  };
  answer(() => ({ body: JSON.stringify(body), headers: { "x-inertia": "true", "content-type": "application/json" } }));
  await user.click(menuLink("Files"));
  await heading("Files");
  await answered();
  answer(() => held().reply);
  sent.length = 0;

  act(() => window.history.back());
  await heading("Tasks");
  await waitFor(() => expect(sent).toHaveLength(1));
  act(() => void postOnce("/logout"));

  await waitFor(() => expect(sent).toHaveLength(2));
  expect(sent[1]!.headers["X-CSRF-TOKEN"]).toBe("second");
});

// TODO-CASE a request beside the pages that %s keeps the pages only if the sign-in has not ended
test.each<[string, () => Response, boolean]>([
  ["is answered with 401", () => new Response("", { status: 401 }), false],
  ["is led to the sign-in page", () => Object.defineProperties(new Response(""), { redirected: { value: true }, url: { value: `${location.origin}/login` } }), false],
  ["is refused for a passkey that is not accepted", () => Response.json({ code: "PASSKEY_NOT_ACCEPTED" }, { status: 401 }), true],
])("a request beside the pages that %s keeps the pages only if the sign-in has not ended", async (_, response, stays) => {
  const disk = withDisk();
  await openedIssues();
  keepOne();
  await vi.waitFor(() => expect(disk.stores.pages.has("/kept-beside")).toBe(true));
  vi.spyOn(globalThis, "fetch").mockResolvedValue(response());

  await ask("/api/search?q=a");

  expect(stillKept()).toBe(stays);
  await vi.waitFor(() => expect(disk.stores.pages.has("/kept-beside")).toBe(stays));
});

// TODO-CASE a page request that is refused without a page forgets the kept pages
test("a page request that is refused without a page forgets the kept pages", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const { user, answer, answered } = await openedIssues();
  keepOne();
  answer(() => ({ status: 401, body: "{}" }));

  await user.click(menuLink("Tasks"));
  await answered();

  expect(stillKept()).toBe(false);
});

// TODO-CASE what was kept on the disk comes back only for the owner (%s)
test.each([true, false])("what was kept on the disk comes back only for the owner (%s)", async (owner) => {
  const disk = withDisk();
  disk.stores.pages.set("/kept-before", { component: "tasks", url: "/kept-before", props: {}, keptAlong: {}, at: Date.now(), buster: "test en desktop" });

  await openPage("tasks", { app: { owner } });

  await vi.waitFor(() => {
    expect(keptPage("/kept-before") !== undefined).toBe(owner);
    expect(disk.stores.pages.has("/kept-before")).toBe(owner);
  });
});

// TODO-CASE a page of one who is not the owner is not kept
test("a page of one who is not the owner is not kept", async () => {
  const tasks = sample("tasks");
  const { user, answer, answered } = await openPage("tasks", { app: { owner: false } });
  answer(() => ({ page: tasks }));

  await user.click(menuLink("Tasks"));
  await heading("Tasks");
  await answered();

  expect(keptPage(tasks.url)).toBeUndefined();
});

// TODO-CASE an answer that says something once (%s) is not kept
test.each(["flashKey", "flashWarningKey"])("an answer that says something once (%s) is not kept", async (name) => {
  await openPage("tasks");
  const answer = answerOf("/said-once", "tasks");

  keepPage({ ...answer, props: { ...answer.props, [name]: "flash.saved" } }, askedNow());

  expect(keptPage("/said-once")).toBeUndefined();
});

// TODO-CASE beyond the number that is kept, the page used longest ago goes, from memory and disk
test("beyond the number that is kept, the page used longest ago goes, from memory and disk", async () => {
  const disk = withDisk();
  await openPage("tasks");
  const keep = (index: number) => keepPage(answerOf(`/many-${index}`, "tasks"), askedNow());
  for (let index = 0; index < KEPT; index += 1) keep(index);
  await vi.waitFor(() => expect(disk.stores.pages.size).toBe(KEPT));
  expect(keptPage("/many-0")).toBeDefined();

  keep(KEPT);

  expect(keptPage("/many-1")).toBeUndefined();
  expect(keptPage("/many-0")).toBeDefined();
  await vi.waitFor(() => {
    expect(disk.stores.pages.has(`/many-${KEPT}`)).toBe(true);
    expect(disk.stores.pages.has("/many-1")).toBe(false);
  });
});

// TODO-CASE keeping a page takes out of the disk what has grown too old meanwhile
test("keeping a page takes out of the disk what has grown too old meanwhile", async () => {
  const disk = withDisk();
  await openPage("tasks");
  vi.useFakeTimers({ toFake: ["Date"] });
  keepPage(answerOf("/grows-old", "tasks"), askedNow());
  await vi.waitFor(() => expect(disk.stores.pages.has("/grows-old")).toBe(true));

  vi.setSystemTime(Date.now() + MAX_AGE);
  keepPage(answerOf("/new", "tasks"), askedNow());

  await vi.waitFor(() => expect([...disk.stores.pages.keys()]).toEqual(["/new"]));
});

// TODO-CASE a write that a page cannot take after its check failed is told as that, with the way to try again
test("a write that a page cannot take after its check failed is told as that, with the way to try again", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const attachments = sample("files");
  const { user, answer } = await openPage(attachments);
  answer(() => Promise.reject(new Error("connection lost")));
  await comeBack();
  await screen.findByText(t("navigation.failed"));

  act(() => void postOnce("/projects/1", {}));

  expect(screen.getAllByText(t("navigation.failed"))).toHaveLength(2);
  expect(screen.queryByText(t("navigation.refreshing"))).toBeNull();
  answer(() => ({ page: attachments }));
  await user.click(screen.getAllByRole("button", { name: t("navigation.retry") }).at(-1)!);
  await waitFor(() => expect(screen.queryByText(t("navigation.failed"))).toBeNull());
});

// TODO-CASE a write after the session ended is told as that
test("a write after the session ended is told as that", async () => {
  const signIn = sample("signIn");
  const { answer } = await openedIssues();
  answer(() => ({ page: signIn }));
  await comeBack();
  await screen.findByText(t("navigation.expired"));

  act(() => void postOnce("/projects/1", {}));

  expect(screen.getByText(t("navigation.sessionExpired"))).toBeTruthy();
});

// TODO-CASE a check that takes long is shown and what writes looks locked, without losing the focus
test("a check that takes long is shown and what writes looks locked, without losing the focus", async () => {
  const { answer } = await openPage("files");
  answer(() => held().reply);
  const button = save();
  button.focus();
  vi.useFakeTimers();

  await comeBack();
  await act(() => vi.advanceTimersByTimeAsync(SLOW_MS - 1));
  expect(screen.getAllByText(t("navigation.checking"))).toHaveLength(1);
  expect(button.closest("fieldset")!.className).not.toContain("opacity-50");

  await act(() => vi.advanceTimersByTimeAsync(1));
  const said = screen.getAllByText(t("navigation.checking"));
  expect(said.filter((one) => !one.closest("[aria-hidden='true']"))).toHaveLength(1);
  expect(said).toHaveLength(2);
  expect(button.closest("fieldset")!.className).toContain("opacity-50");
  expect(button.matches(":disabled")).toBe(false);
});

// TODO-CASE a navigation that a newer one replaced before it was sent is not sent
test("a navigation that a newer one replaced before it was sent is not sent", async () => {
  const { sent, answer, answered } = await kept();
  const specs = sample("notes");
  answer(() => ({ page: specs }));

  fireEvent.click(menuLink("Files"));
  fireEvent.click(menuLink("Notes"));
  await heading("Notes");
  await answered();

  expect(sent.map((one) => new URL(one.url, location.origin).pathname)).toEqual(["/notes"]);
});

/** A page of one who is signed in, whom using the console does not sign out. */
async function signedIn() {
  const files = sample("files");
  const opened = await openPage("tasks");
  opened.answer(() => ({ page: files }));
  await opened.user.click(menuLink("Files"));
  await heading("Files");
  await opened.answered();
  expect(told.ended, "still signed in").toBe(0);
  return opened;
}

// TODO-CASE what the application keeps for the signed-in person is forgotten when %s
test.each<[string, () => Promise<unknown>]>([
  [
    "a request beside the pages is refused",
    async () => {
      await signedIn();
      vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("", { status: 401 }));
      await ask("/api/search?q=a");
    },
  ],
  [
    "the person signs out",
    async () => {
      const signIn = sample("signIn");
      const { answer, answered } = await signedIn();
      answer(() => ({ page: signIn }));
      act(() => void postOnce("/logout"));
      await answered();
    },
  ],
  ["the document opens at the sign-in page", () => openPage("signIn", { app: { signedIn: false } })],
])("what the application keeps for the signed-in person is forgotten when %s", async (_, end) => {
  await end();

  await waitFor(() => expect(told.ended).toBeGreaterThan(0));
});
