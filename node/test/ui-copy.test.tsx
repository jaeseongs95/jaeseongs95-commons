// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The copy button against what a browser can do to it.
import { act, cleanup, fireEvent, screen } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { CopyButton } from "../src/ui/text.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UNIT");

beforeEach(async () => {
  await texts("en");
  vi.spyOn(console, "error").mockImplementation(() => {});
});
afterEach(() => {
  vi.useRealTimers();
  Reflect.deleteProperty(navigator, "clipboard");
});

const withClipboard = (clipboard: unknown) => Object.defineProperty(navigator, "clipboard", { value: clipboard, configurable: true });
const press = () => act(async () => void fireEvent.click(screen.getByRole("button")));

// TODO-CASE a copy that the browser refuses, or a page without a clipboard, is told as a failure
test("a copy that the browser refuses, or a page without a clipboard, is told as a failure", async () => {
  for (const clipboard of [{ writeText: () => Promise.reject(new DOMException("denied", "NotAllowedError")) }, undefined]) {
    cleanup();
    withClipboard(clipboard);
    show(<CopyButton text="value" />);
    await press();
    expect(screen.getByRole("status").textContent).toBe(t("ui.copyFailed"));
  }
});

// TODO-CASE a copy button that left the page leaves no timer behind
test("a copy button that left the page leaves no timer behind", async () => {
  vi.useFakeTimers();
  withClipboard({ writeText: () => Promise.resolve() });
  const shown = show(<CopyButton text="value" />);
  await press();
  expect(screen.getByRole("status").textContent).toBe(t("ui.copied"));
  shown.unmount();
  expect(vi.getTimerCount()).toBe(0);
});
