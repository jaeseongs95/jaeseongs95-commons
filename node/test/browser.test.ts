// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the pages read from the browser: a composition of letters, the network, the focus of an old page and a long wait.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { act, renderHook } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";
import { mayFetchAhead, onNetworkChange } from "../src/core/connection.js";
import { holdComposingEnter, isComposingEnter } from "../src/core/ime.js";
import { useLate } from "../src/core/late.js";
import { resetPageState, setStanding, SLOW_MS, takeFocusBack, usePageState } from "../src/core/page-state.js";
import { tellTrouble, useTrouble } from "../src/core/trouble.js";

veridgerKind("UNIT");

afterEach(() => {
  resetPageState(false);
  tellTrouble(null);
  document.body.replaceChildren();
});

const onNetwork = (connection: object) => Object.defineProperty(navigator, "connection", { configurable: true, value: connection });

/** A key as the browser tells it, at a time of its own. */
function enter(timeStamp: number, isComposing = false) {
  const event = new KeyboardEvent("keydown", { key: "Enter", isComposing, cancelable: true });
  Object.defineProperty(event, "timeStamp", { value: timeStamp });
  return event;
}

// TODO-CASE an Enter of a composition, also the one that comes just after its end, is not a command
test("an Enter of a composition, also the one that comes just after its end, is not a command", () => {
  const ended = new CompositionEvent("compositionend", { bubbles: true });
  Object.defineProperty(ended, "timeStamp", { value: 1_000 });
  document.dispatchEvent(ended);

  expect(isComposingEnter(enter(5_000, true))).toBe(true);
  expect(isComposingEnter(enter(1_005))).toBe(true);
  expect(isComposingEnter(enter(996)), "with the earlier time on the key").toBe(true);
  expect(isComposingEnter(enter(1_050))).toBe(false);
  expect(isComposingEnter(new KeyboardEvent("keydown", { key: "a", isComposing: true }))).toBe(false);

  const prevented = vi.fn();
  holdComposingEnter({ nativeEvent: enter(1_001), key: "Enter", preventDefault: prevented } as unknown as Parameters<
    typeof holdComposingEnter
  >[0]);
  expect(prevented).toHaveBeenCalled();
});

// TODO-CASE nothing is fetched ahead where data is saved or paid for, and a touch needs a network that says it is free
test("nothing is fetched ahead where data is saved or paid for, and a touch needs a network that says it is free", () => {
  for (const [connection, pointer, touch] of [
    [{}, true, false],
    [{ type: "cellular" }, false, false],
    [{ saveData: true, type: "wifi" }, false, false],
    [{ type: "wifi" }, true, true],
    [{ type: "ethernet" }, true, true],
  ] as const) {
    onNetwork(connection);
    expect([mayFetchAhead(), mayFetchAhead(true)], JSON.stringify(connection)).toEqual([pointer, touch]);
  }
});

// TODO-CASE a change of the network is told until the listener is taken off
test("a change of the network is told until the listener is taken off", () => {
  const network = new EventTarget();
  onNetwork(network);
  const told = vi.fn();

  const stop = onNetworkChange(told);
  network.dispatchEvent(new Event("change"));
  stop();
  network.dispatchEvent(new Event("change"));

  expect(told).toHaveBeenCalledTimes(1);
});

// TODO-CASE the focus that an old page took away comes back once the page is current again
test("the focus that an old page took away comes back once the page is current again", () => {
  const input = document.createElement("input");
  input.id = "name";
  document.body.append(input);
  input.focus();

  setStanding("checking");
  input.blur();
  takeFocusBack();
  expect(document.activeElement, "not while the page is old").toBe(document.body);
  setStanding("current");
  takeFocusBack();

  expect(document.activeElement).toBe(input);
});

// TODO-CASE a check that takes longer than a moment is told as slow
test("a check that takes longer than a moment is told as slow", () => {
  vi.useFakeTimers();
  const state = renderHook(() => usePageState()).result;

  act(() => setStanding("checking"));
  act(() => void vi.advanceTimersByTime(SLOW_MS - 1));
  expect(state.current.slow).toBe(false);
  act(() => void vi.advanceTimersByTime(1));
  expect(state.current.slow).toBe(true);
  act(() => setStanding("current"));
  expect(state.current.slow).toBe(false);
});

// TODO-CASE a wait is told only once it has lasted, and no longer after it ends
test("a wait is told only once it has lasted, and no longer after it ends", () => {
  vi.useFakeTimers();
  const { result, rerender } = renderHook((waiting: boolean) => useLate(waiting), { initialProps: true });

  act(() => void vi.advanceTimersByTime(499));
  expect(result.current).toBe(false);
  act(() => void vi.advanceTimersByTime(1));
  expect(result.current).toBe(true);
  rerender(false);
  expect(result.current).toBe(false);
});

// TODO-CASE there is at most one trouble of a request, and the next one takes it away
test("there is at most one trouble of a request, and the next one takes it away", () => {
  const trouble = renderHook(() => useTrouble()).result;

  act(() => tellTrouble({ key: "navigation.loadFailed", write: false }));
  act(() => tellTrouble({ key: "navigation.writeFailed", write: true }));
  expect(trouble.current).toEqual({ key: "navigation.writeFailed", write: true });
  act(() => tellTrouble(null));

  expect(trouble.current).toBeNull();
});
