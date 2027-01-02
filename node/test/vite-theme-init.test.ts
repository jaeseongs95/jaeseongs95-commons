// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The script that sets the theme before the first paint, and the plugin that serves and builds it.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test, vi } from "vitest";
import { themeInit, themeInitScript } from "../src/vite/theme-init.js";

veridgerKind("UNIT");

afterEach(() => {
  localStorage.clear();
  document.documentElement.removeAttribute("data-theme");
});

const run = (script: string) => new Function(script)();

// TODO-CASE the theme is set before the first paint from what was chosen, also when the storage is blocked
test("the theme is set before the first paint from what was chosen, also when the storage is blocked", () => {
  const script = themeInitScript("app.theme");

  localStorage.setItem("app.theme", "dark");
  run(script);
  expect(document.documentElement.dataset.theme).toBe("dark");

  vi.spyOn(window, "matchMedia").mockReturnValue({ matches: true } as MediaQueryList);
  localStorage.setItem("app.theme", "light");
  run(script);
  expect(document.documentElement.dataset.theme).toBe("light");

  localStorage.clear();
  run(script);
  expect(document.documentElement.dataset.theme).toBe("dark");

  vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
    throw new DOMException("blocked", "SecurityError");
  });
  vi.spyOn(window, "matchMedia").mockReturnValue({ matches: false } as MediaQueryList);
  run(script);
  expect(document.documentElement.dataset.theme).toBe("light");
});

// TODO-CASE a key with quotes and replacement signs reaches the script as it is
test("a key with quotes and replacement signs reaches the script as it is", () => {
  const key = 'a"b$&\\c';
  localStorage.setItem(key, "dark");

  run(themeInitScript(key));

  expect(document.documentElement.dataset.theme).toBe("dark");
});

// TODO-CASE the build emits theme-init.js and the development server answers it under the base only
test("the build emits theme-init.js and the development server answers it under the base only", () => {
  const plugin = themeInit({ storageKey: "app.theme" });
  const emitFile = vi.fn();
  (plugin.generateBundle as unknown as (this: object) => void).call({ emitFile });
  expect(emitFile).toHaveBeenCalledWith({ type: "asset", fileName: "theme-init.js", source: themeInitScript("app.theme") });

  type Handler = (request: { url: string }, response: object, next: () => void) => void;
  let handler: Handler | undefined;
  (plugin.configResolved as unknown as (config: { base: string }) => void)({ base: "/app/" });
  (plugin.configureServer as unknown as (server: object) => void)({
    middlewares: { use: (added: Handler) => (handler = added) },
  });
  const response = { setHeader: vi.fn(), end: vi.fn() };
  const next = vi.fn();

  handler!({ url: "/app/theme-init.js?v=1" }, response, next);
  expect(response.end).toHaveBeenCalledWith(themeInitScript("app.theme"));
  expect(next).not.toHaveBeenCalled();

  handler!({ url: "/theme-init.js" }, response, next);
  expect(next).toHaveBeenCalledOnce();
  expect(response.end).toHaveBeenCalledOnce();
});
