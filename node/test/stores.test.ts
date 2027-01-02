// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the browser keeps of the choices of a person: the theme, the columns of a list and the rows of a page.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { clampWidth, columnStore, MIN_WIDTH } from "../src/core/columns.js";
import { fittingRows, rowStore } from "../src/core/rows.js";
import { themeStore } from "../src/core/theme.js";

veridgerKind("UNIT");

const KEYS = ["title", "id", "status", "owner"];
const ROWS = { cookie: "SAMPLE_ROWS", sizes: [10, 15, 25, 50, 100] };

/** What the server is told about the rows of a list, or undefined while it is told nothing. */
const toldRows = () => /(?:^|; )SAMPLE_ROWS=([^;]*)/.exec(document.cookie)?.[1];

const forget = () => {
  localStorage.clear();
  document.cookie = "SAMPLE_ROWS=; Path=/; Max-Age=0";
  document.documentElement.removeAttribute("data-theme");
};

const refuse = () => {
  throw new DOMException("blocked", "SecurityError");
};

const blockStorage = () => {
  vi.spyOn(console, "error").mockReturnValue(undefined);
  vi.spyOn(Storage.prototype, "setItem").mockImplementation(refuse);
  vi.spyOn(Storage.prototype, "getItem").mockImplementation(refuse);
  vi.spyOn(Storage.prototype, "removeItem").mockImplementation(refuse);
};

beforeEach(forget);
afterEach(() => {
  vi.restoreAllMocks();
  forget();
});

// TODO-CASE a chosen theme is kept under the key of the application, and the system choice is forgotten again
test("a chosen theme is kept under the key of the application, and the system choice is forgotten again", () => {
  const { setTheme, useTheme } = themeStore("sample.theme");
  const chosen = renderHook(() => useTheme()).result;

  act(() => setTheme("dark"));
  expect(localStorage.getItem("sample.theme")).toBe("dark");
  expect(document.documentElement.dataset.theme).toBe("dark");
  expect(chosen.current).toBe("dark");

  act(() => setTheme("system"));
  expect(localStorage.getItem("sample.theme")).toBeNull();
  expect(document.documentElement.dataset.theme).toBe("light");
  expect(chosen.current).toBe("system");
});

// TODO-CASE a theme that the browser cannot keep is still the chosen one, and the theme of the system is followed
test("a theme that the browser cannot keep is still the chosen one, and the theme of the system is followed", () => {
  blockStorage();
  let dark = false;
  let changed = () => {};
  vi.spyOn(window, "matchMedia").mockImplementation(
    () =>
      ({
        get matches() {
          return dark;
        },
        addEventListener: (_: string, listener: () => void) => (changed = listener),
        removeEventListener() {},
      }) as unknown as MediaQueryList,
  );
  const { followSystemTheme, setTheme, useTheme } = themeStore("sample.theme");
  const chosen = renderHook(() => useTheme()).result;

  act(() => setTheme("dark"));
  expect(chosen.current).toBe("dark");

  const stop = followSystemTheme();
  act(() => setTheme("system"));
  expect(document.documentElement.dataset.theme).toBe("light");
  dark = true;
  changed();
  expect(document.documentElement.dataset.theme).toBe("dark");
  stop();
});

// TODO-CASE a broken layout, and columns that are new or gone, do not break the list
test("a broken layout, and columns that are new or gone, do not break the list", () => {
  const { useColumns } = columnStore("sample.columns");
  const read = (raw: string, keys = KEYS) => {
    localStorage.setItem("sample.columns.specs", raw);
    const { order, widths } = renderHook(() => useColumns("specs", keys)).result.current;
    return { order, widths };
  };

  for (const broken of ["", "...", "~120", "{}", "title~abc", "gone~90", "constructor.__proto__~70"]) {
    expect(read(broken), broken).toEqual({ order: KEYS, widths: {} });
  }
  expect(read("status~120.gone~90.title.status~300"), "a column that is gone and a second mention are left out").toEqual({
    order: ["status", "owner", "title", "id"],
    widths: { status: 120 },
  });
  expect(
    read("owner.status.id.title", ["title", "id", "new", "status", "owner"]).order,
    "a new column follows the one before it",
  ).toEqual(["owner", "status", "id", "new", "title"]);
  expect(read("title~1.id~99999").widths, "a column is as wide as the person made it").toEqual({ title: MIN_WIDTH, id: 99999 });
  expect(read(`title~${"9".repeat(400)}.id~90`).widths, "a number too long to be one is no width").toEqual({ id: 90 });
});

// TODO-CASE the order, the kept columns and the widths of a list are one text under the prefix and the name of the list
test("the order, the kept columns and the widths of a list are one text under the prefix and the name of the list", () => {
  const { useColumns } = columnStore("sample.columns");
  const columns = renderHook(() => useColumns("issues", KEYS)).result;

  act(() => columns.current.move("owner", 0));
  act(() => columns.current.keep("id", true));
  act(() => columns.current.resize("title", 120.5));
  expect(localStorage.getItem("sample.columns.issues")).toBe("owner.title~121.id+.status");
  expect(columns.current.changed).toBe(true);

  act(() => columns.current.reset());
  expect(localStorage.getItem("sample.columns.issues")).toBeNull();
  expect(columns.current.changed).toBe(false);
});

// TODO-CASE a browser that keeps nothing still lets the columns be changed while the page is open
test("a browser that keeps nothing still lets the columns be changed while the page is open", () => {
  blockStorage();
  const { useColumns } = columnStore("sample.columns");
  const columns = renderHook(() => useColumns("adrs", KEYS)).result;

  act(() => columns.current.move("owner", 0));

  expect(columns.current.order).toEqual(["owner", "title", "id", "status"]);
  expect(console.error).toHaveBeenCalled();
});

// TODO-CASE a width is rounded up to a whole pixel and is never under the least one
test("a width is rounded up to a whole pixel and is never under the least one", () => {
  expect(clampWidth(100.1)).toBe(101);
  expect(clampWidth(1)).toBe(MIN_WIDTH);
});

// TODO-CASE the server is told the chosen number of rows, else the one that the window showed, marked as such
test("the server is told the chosen number of rows, else the one that the window showed, marked as such", () => {
  const rows = rowStore("sample.rows", ROWS);

  rows.rememberRows(null);
  expect(toldRows()).toBeUndefined();
  rows.rememberRows(10);
  expect(toldRows()).toBe("fit-10");
  rows.rememberRows(null);
  expect(toldRows(), "with neither, what was told last stays").toBe("fit-10");

  rows.chooseRows(50);
  expect(localStorage.getItem("sample.rows")).toBe("50");
  expect(toldRows()).toBe("50");
  rows.rememberRows(15);
  expect(toldRows(), "the choice wins over what fits").toBe("50");
  expect(rowStore("sample.rows", ROWS).chosenRows()).toBe(50);
});

// TODO-CASE a number of rows that the list does not offer is no choice, and a choice that cannot be kept holds for the page
test("a number of rows that the list does not offer is no choice, and a choice that cannot be kept holds for the page", () => {
  localStorage.setItem("sample.rows", "7");
  expect(rowStore("sample.rows", ROWS).chosenRows()).toBeNull();

  blockStorage();
  const rows = rowStore("sample.rows", ROWS);
  expect(rows.chosenRows()).toBeNull();
  rows.chooseRows(25);
  expect(rows.chosenRows()).toBe(25);
  expect(toldRows()).toBe("25");
  expect(() => rowStore("sample.rows", { ...ROWS, sizes: [] })).toThrow(RangeError);
});

// TODO-CASE the rows of a page are the largest size that the window shows, up to the most of the list
test("the rows of a page are the largest size that the window shows, up to the most of the list", () => {
  const list = document.createElement("ul");
  list.append(document.createElement("li"));
  let height = 40;
  // rows from 200 pixels down, in the window of 768
  vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(() => new DOMRect(0, 200, 800, height));

  expect(fittingRows(list, ROWS.sizes, 25)).toBe(10);
  height = 20;
  expect(fittingRows(list, ROWS.sizes, 25)).toBe(15);
  height = 9;
  expect(fittingRows(list, ROWS.sizes, 25)).toBe(25);
  height = 400;
  expect(fittingRows(list, ROWS.sizes, 25)).toBe(10);
  height = 0;
  expect(fittingRows(list, ROWS.sizes, 25), "a list that is not laid out tells nothing").toBeNull();
});
