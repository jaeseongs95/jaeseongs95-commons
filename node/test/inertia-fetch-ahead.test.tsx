// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What fetching a page ahead promises: it costs nothing where data is paid for, starts nothing, and never stands in the way.
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test, vi } from "vitest";
import { AHEAD_GAP_MS, fetchAhead } from "../src/inertia/fetch-ahead.js";
import { APP, closePage, heading, held, menuLink, openPage, sample } from "./console-app.js";

veridgerKind("UNIT");

const onNetwork = (connection: object) => Object.defineProperty(navigator, "connection", { configurable: true, value: connection });

/** What a test started, ended also when it failed (src/testing/setup.ts gives the browser its connection back). */
const started: (() => void)[] = [];
afterEach(() => {
  started.splice(0).forEach((end) => end());
  closePage();
});

/** A screen with a pointer that can rest on a link. */
function withPointer(): void {
  vi.spyOn(window, "matchMedia").mockImplementation((query) => ({ matches: query === "(hover: hover)", media: query, addEventListener() {}, removeEventListener() {} }) as unknown as MediaQueryList);
}

/** Starts to fetch the menu ahead from the page of the tasks; no code is fetched, only pages. */
const startAhead = (menu: string[] = ["/files", "/notes"]) => started.push(fetchAhead({ ...sample("tasks").props, app: APP }, "desktop", () => menu, []));

// TODO-CASE a link under the pointer is fetched; one that fails is silent and does not stand in the way of the click
test("a link under the pointer is fetched; one that fails is silent and does not stand in the way of the click", async () => {
  withPointer();
  const files = sample("files");
  const { user, sent, answer, answered } = await openPage("tasks");
  answer(() => Promise.reject(new Error("connection lost")));

  await user.hover(menuLink("Files"));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0]!.headers["Purpose"]).toBe("prefetch");
  await answered();
  expect(screen.queryByRole("alert")).toBeNull();

  answer(() => ({ page: files }));
  await user.click(menuLink("Files"));
  expect(await heading("Files")).toBeTruthy();
});

// TODO-CASE a touch on a link fetches it only on a network of one's own (%s, saving data %s)
test.each([
  ["wifi", false, 1],
  ["ethernet", false, 1],
  ["cellular", false, 0],
  ["wifi", true, 0],
])("a touch on a link fetches it only on a network of one's own (%s, saving data %s)", async (type, saveData, requests) => {
  onNetwork({ type, saveData });
  const { sent } = await openPage("tasks");

  fireEvent.touchStart(menuLink("Files"));
  // a whole turn of the event loop, so that a request that should not be there has had the time to leave
  await act(() => new Promise<void>((done) => setImmediate(done)));

  await waitFor(() => expect(sent).toHaveLength(requests));
});

// TODO-CASE an address that starts something is fetched ahead neither by its link nor with the menu
test("an address that starts something is fetched ahead neither by its link nor with the menu", async () => {
  withPointer();
  onNetwork({ type: "wifi" });
  const { sent, answer } = await openPage("tasks");
  answer(() => ({ page: sample("files") }));
  // before the pointer: what a hover would start after its delay is then run by the advance below
  vi.useFakeTimers();

  fireEvent.mouseEnter(menuLink("Confirm"));
  fireEvent.touchStart(menuLink("Confirm"));
  startAhead(["/logout", "/reauth", "/files"]);
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 5));

  expect(sent.map((one) => one.url)).toEqual(["/files"]);
});

// TODO-CASE on a desktop the pages of the menu are fetched one after the other
test("on a desktop the pages of the menu are fetched one after the other", async () => {
  const { sent, answer } = await openPage("tasks");
  const first = held();
  answer(() => first.reply);
  vi.useFakeTimers();
  startAhead();

  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 3));
  expect(sent).toHaveLength(1);

  first.release({ page: sample("files") });
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 2));
  expect(sent.map((one) => one.url)).toEqual(["/files", "/notes"]);
});

// TODO-CASE on a cellular network nothing is fetched ahead: not the menu, not under a pointer, not at a touch
test("on a cellular network nothing is fetched ahead: not the menu, not under a pointer, not at a touch", async () => {
  withPointer();
  onNetwork({ type: "cellular" });
  const { sent } = await openPage("tasks");
  vi.useFakeTimers();
  startAhead();

  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 3));
  fireEvent.touchStart(menuLink("Files"));
  fireEvent.mouseEnter(menuLink("Files"));
  // longer than the delay of a hover
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS));

  expect(sent).toHaveLength(0);
});

// TODO-CASE a desktop that does not say which network it is on fetches the menu and what is under the pointer
test("a desktop that does not say which network it is on fetches the menu and what is under the pointer", async () => {
  withPointer();
  onNetwork({});
  const { user, sent } = await openPage("tasks");

  await user.hover(menuLink("Files"));
  await waitFor(() => expect(sent).toHaveLength(1));
  vi.useFakeTimers();
  startAhead(["/notes"]);
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 2));

  expect(sent.map((one) => one.url)).toEqual(["/files", "/notes"]);
});

// TODO-CASE a network that changes counts from the next fetch
test("a network that changes counts from the next fetch", async () => {
  const network = Object.assign(new EventTarget(), { type: "cellular" });
  onNetwork(network);
  const { sent } = await openPage("tasks");
  vi.useFakeTimers();
  startAhead();
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 3));
  expect(sent).toHaveLength(0);

  network.type = "wifi";
  network.dispatchEvent(new Event("change"));
  await act(() => vi.advanceTimersByTimeAsync(AHEAD_GAP_MS * 2));

  expect(sent[0]?.url).toBe("/files");
});
