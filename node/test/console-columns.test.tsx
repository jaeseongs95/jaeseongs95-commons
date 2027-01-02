// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The columns of the table of a tablet and a desktop: their order and widths, and what gives way where the box is too narrow.
import { act, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import type { ReactNode } from "react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { createKit } from "../src/console/desktop/kit.js";
import { type Column, KitContext } from "../src/console/kit.js";
import { RecordTable } from "../src/console/table.js";
import { columnStore, MIN_WIDTH } from "../src/core/columns.js";
import { t } from "../src/core/i18n.js";
import { type Running, setRunning } from "../src/inertia/running.js";
import { sampleFrame } from "./console-site.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UI");

const kit = createKit(sampleFrame({ signedOut: 0, devices: [] }));

beforeEach(async () => {
  await texts("en");
  localStorage.clear();
  // the table asks the running console for the columns that the person chose
  setRunning({ stores: { columns: columnStore("sample.columns") } } as unknown as Running);
});
afterEach(() => {
  vi.restoreAllMocks();
  setRunning(null);
  localStorage.clear();
});

type Row = { id: number };

function table(columns: Column<Row>[], options: { name?: string; kept?: string; tall?: boolean; plain?: boolean; actions?: boolean } = {}) {
  const name = options.name ?? "room";
  if (options.kept !== undefined) localStorage.setItem(`sample.columns.${name}`, options.kept);
  const wrap = (node: ReactNode) => <KitContext value={kit}>{node}</KitContext>;
  return show(
    wrap(
      <RecordTable
        name={name}
        label="Room"
        top="top-0"
        tall={options.tall}
        plain={options.plain}
        rows={[{ id: 1 }]}
        rowKey={(row) => row.id}
        columns={columns}
        actions={options.actions ? () => [] : undefined}
        item={() => ({ title: "one" })}
        empty={null}
      />,
    ),
  );
}

const words = (key: string, header: string, extra: Partial<Column<Row>> = {}): Column<Row> => ({ key, header, cell: () => header.toLowerCase(), ...extra });
const FOUR = [words("title", "Title", { main: true }), words("id", "ID"), words("status", "Status"), words("owner", "Owner")];
const MANY = [...FOUR, words("a", "A"), words("b", "B"), words("c", "C")];
const heads = () => screen.getAllByRole("columnheader").map((head) => head.getAttribute("aria-label") ?? head.textContent);
const stored = (name = "room") => localStorage.getItem(`sample.columns.${name}`);
const settingsButton = () => screen.getByRole("button", { name: /^Column settings/ });

/** A box of 500 in which every head takes 100. */
function columnsOfAHundredPixels(): void {
  const width = (element: HTMLElement) =>
    element instanceof HTMLTableElement
      ? element.querySelectorAll("thead th:not([aria-hidden])").length * 100
      : element.querySelector(":scope > table")
        ? 500
        : 0;
  vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
    return width(this);
  });
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockImplementation(function (this: HTMLElement) {
    return width(this);
  });
}

// TODO-CASE the order and the widths of the columns are changed with buttons and can be given back
test("the order and the widths of the columns are changed with buttons and can be given back", async () => {
  const user = userEvent.setup();
  table(FOUR);
  const before = heads();
  const [first, second] = before as [string, string];
  expect(first, "the column that numbers the rows stands first").toBe("ID");

  await user.click(screen.getByRole("button", { name: t("ui.columns.settings") }));
  const settings = await screen.findByRole("dialog", { name: t("ui.columns.settings") });
  const button = (action: string, column: string) => within(settings).getByRole("button", { name: t(`ui.columns.${action}`, column) });
  await user.click(button("backward", first));
  expect(heads()).toEqual([second, first, ...before.slice(2)]);
  expect(document.activeElement, "the button that was pressed keeps the focus").toBe(button("backward", first));
  await user.click(button("wider", second));
  expect(stored()).toContain("~");

  await user.click(within(settings).getByRole("button", { name: t("ui.columns.reset") }));
  expect(heads()).toEqual(before);
  expect(stored()).toBeNull();
});

// TODO-CASE the edge of a head changes the width with the arrow keys, and Home gives the column its own width back
test("the edge of a head changes the width with the arrow keys, and Home gives the column its own width back", async () => {
  const user = userEvent.setup();
  table(FOUR);
  const edge = () => screen.getByRole<HTMLInputElement>("slider", { name: t("ui.columns.resize", "Title") });
  const width = () => Number(edge().value);

  act(() => edge().focus());
  await user.keyboard("{ArrowRight}{ArrowRight}");
  expect(width()).toBe(MIN_WIDTH + 32);
  await user.keyboard("{ArrowLeft}");
  expect(width()).toBe(MIN_WIDTH + 16);
  await user.keyboard("{Home}");
  expect(stored() ?? "").not.toContain("title~");
});

// TODO-CASE the column settings name the columns that a list leaves out, show one on request and keep that choice
test("the column settings name the columns that a list leaves out, show one on request and keep that choice", async () => {
  columnsOfAHundredPixels();
  const user = userEvent.setup();
  table(MANY, { tall: true });
  const left = Number(/\d+/.exec(settingsButton().getAttribute("aria-label")!)![0]);
  expect(left).toBeGreaterThan(0);
  expect(settingsButton().getAttribute("aria-label")).toBe(t("ui.columns.settingsLeft", left));

  await user.click(settingsButton());
  const settings = await screen.findByRole("dialog", { name: t("ui.columns.settings") });
  const named = () =>
    within(within(settings).getByRole("region", { name: t("ui.columns.left") }))
      .getAllByRole("listitem")
      .map((item) => item.textContent!);
  expect(named()).toHaveLength(left);
  const column = named()[0]!;
  expect(heads()).not.toContain(column);
  const press = (action: string) => user.click(within(settings).getByRole("button", { name: t(`ui.columns.${action}`, column) }));
  await press("show");
  expect(heads(), "a column that the person asks for is shown, and another leaves room for it").toContain(column);
  expect(document.activeElement, "the focus goes with the column").toBe(within(settings).getByRole("button", { name: t("ui.columns.leaveOut", column) }));
  expect(stored(), "the browser keeps the choice").not.toBeNull();
  await press("leaveOut");
  expect(heads()).not.toContain(column);
  expect(stored()).toBeNull();
});

// TODO-CASE the column settings need no subgrid and the list hides no column by the width of the screen
test("the column settings need no subgrid and the list hides no column by the width of the screen", async () => {
  const user = userEvent.setup();
  table(MANY, { tall: true });
  for (const cell of document.querySelectorAll("th, td")) expect(cell.className).not.toMatch(/@max-\S+:hidden/);
  await user.click(screen.getByRole("button", { name: t("ui.columns.settings") }));
  const settings = await screen.findByRole("dialog", { name: t("ui.columns.settings") });
  expect(settings.innerHTML).not.toContain("subgrid");
});

// TODO-CASE with chosen widths from before a column without one still gives way instead of pushing the settings off the screen
test("with chosen widths from before a column without one still gives way instead of pushing the settings off the screen", () => {
  columnsOfAHundredPixels();

  table(MANY, { tall: true, kept: "id~100.title~200" });

  expect(settingsButton().getAttribute("aria-label")).not.toBe(t("ui.columns.settings"));
});

// TODO-CASE the button of the columns takes no column of its own until chosen widths make the list scroll sideways, and then only it stays at the right edge
test("the button of the columns takes no column of its own until chosen widths make the list scroll sideways", () => {
  const head = () => settingsButton().closest("th")!;
  const all = () => screen.getAllByRole("columnheader");
  const plain = table(FOUR, { tall: true });
  expect(head()).toBe(all().at(-1));
  expect(head().hasAttribute("data-column"), "it shares the last head of the data").toBe(true);
  expect(all().every((one) => one.hasAttribute("data-column"))).toBe(true);
  plain.unmount();

  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(500);
  table(FOUR, { tall: true, kept: "id~300.title~300.status~300.owner~300" });
  for (const one of all().filter((cell) => cell.hasAttribute("data-column"))) {
    expect(one.classList.contains("right-0"), one.getAttribute("aria-label")!).toBe(false);
  }
  expect(head()).toBe(all().at(-1));
  expect(head().hasAttribute("data-column"), "the button has a head of its own").toBe(false);
  expect(head().classList.contains("right-0")).toBe(true);
  expect(document.querySelector("tbody tr")!.className).toContain("after:table-cell");
});

// TODO-CASE a list whose width changes with the place of the button of the columns settles
test("a list whose width changes with the place of the button of the columns settles", () => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(500);
  vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
    if (this instanceof HTMLTableElement) return this.querySelector("thead th:not([data-column])") ? 544 : 501;
    return this instanceof HTMLTableCellElement && !this.hasAttribute("data-column") ? 48 : 0;
  });

  table(FOUR, { tall: true });

  expect(screen.getAllByRole("columnheader").every((head) => head.hasAttribute("data-column"))).toBe(true);
  expect(settingsButton().closest("table")).toBeNull();
});

// TODO-CASE what a head says lies over the edge that changes the width of its column
test("what a head says lies over the edge that changes the width of its column", () => {
  table([words("title", "Title", { main: true, sort: { href: "/rooms?sort=title", ariaSort: null } }), words("id", "ID")]);

  const all = screen.getAllByRole("columnheader").filter((head) => head.hasAttribute("data-column"));
  expect(all.some((head) => within(head).queryByRole("link")), "a head that sorts").toBe(true);
  for (const head of all) {
    const name = head.getAttribute("aria-label")!;
    const said = within(head).queryByRole("link") ?? within(head).getByText(name);
    const over = said.closest(".z-1");
    expect(over && head.contains(over) && over.classList.contains("relative"), name).toBe(true);
  }
});

// TODO-CASE the cell that the style draws after chosen widths has the corner of the head, and the last column of data has not
test("the cell that the style draws after chosen widths has the corner of the head, and the last column of data has not", async () => {
  const user = userEvent.setup();
  table([words("title", "Title", { main: true }), words("state", "State")], { plain: true });
  act(() => screen.getByRole("slider", { name: t("ui.columns.resize", "State") }).focus());
  await user.keyboard("{ArrowRight}");

  const last = screen.getAllByRole("columnheader").at(-1)!;
  const row = last.parentElement!.className.split(" ");
  expect(row).toContain("after:table-cell");
  expect(row).toContain("after:rounded-tr-lg");
  // `after:last:` asks for a last child of a pseudo element, which no browser matches
  expect(row.filter((one) => one.startsWith("after:last:"))).toEqual([]);
  expect(last.classList.contains("last:rounded-tr-lg")).toBe(false);
});

const rect = (width: number) => ({ width, height: 20, top: 0, left: 0, right: width, bottom: 20, x: 0, y: 0, toJSON: () => null });

/** The name column is as wide as the room that the others leave, as a browser lays it out. */
function measured(widths: Record<string, number>, room: () => number, sum: (table: Element) => number) {
  vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
    return this instanceof HTMLTableElement ? sum(this) : 0;
  });
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockImplementation(room);
  const style = window.getComputedStyle.bind(window);
  vi.spyOn(window, "getComputedStyle").mockImplementation((element, part) =>
    element.hasAttribute("data-main") ? ({ minWidth: "0px" } as CSSStyleDeclaration) : style(element, part),
  );
  vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function (this: Element) {
    if (this.hasAttribute("data-main")) return rect(room() - sum(this.closest("table")!));
    return rect(widths[this.getAttribute("data-column") ?? ""] ?? 0);
  });
}

// TODO-CASE a column that fits the room of a list comes back also when a wider one that was left out after it does not fit
test("a column that fits the room of a list comes back also when a wider one that was left out after it does not fit", () => {
  const widths: Record<string, number> = { name: 176, wide: 200, narrow: 50 };
  measured(widths, () => 300, (element) =>
    [...element.querySelectorAll("th[data-column]")].reduce((all, head) => all + widths[head.getAttribute("data-column")!]!, 0),
  );

  table([words("name", "Name", { main: true }), words("wide", "Wide", { largeOnly: true }), words("narrow", "Narrow", { largeOnly: true })]);

  expect(heads().filter((head) => head === "Name" || head === "Wide" || head === "Narrow")).toEqual(["Name", "Narrow"]);
});

// TODO-CASE a column that lengthens the page until its scroll bar takes the room of that column stays out, and the list comes to rest
test("a column that lengthens the page until its scroll bar takes the room of that column stays out", () => {
  const shown = () => document.querySelector('th[data-column="extra"]') !== null;
  // the scroll bar of the longer page takes 15 of the 300
  measured({ name: 190, extra: 100 }, () => (shown() ? 285 : 300), () => 190 + (shown() ? 100 : 0));

  table([words("name", "Name", { main: true }), words("extra", "Extra", { largeOnly: true })]);

  expect(heads()).toContain("Name");
  expect(heads()).not.toContain("Extra");
});

/** How the state column differs from a head that starts at the left and does not sort. */
type State = { align?: "end"; sort?: { href: string; ariaSort: string | null } };

/** A list of a name, a state and, on request, a column that gives way first, with the widths that the browser has kept. */
function room(kept: string, { actions = false, extra = false, tall = false, only = false, state = {} as State } = {}) {
  return table(
    [
      { key: "name", header: "Name", main: true, cell: () => "one" },
      ...(only ? [] : [{ key: "state", header: "State", essential: true, cell: () => "open", ...state }]),
      ...(extra ? [{ key: "extra", header: "Extra", largeOnly: true, cell: () => "more" }] : []),
    ],
    { kept, actions, tall },
  );
}

/** The width of the table, of its columns, and what stands in the heads. */
function laidOut() {
  const settings = settingsButton().closest("th")!;
  return {
    width: screen.getByRole("table").getAttribute("width"),
    columns: [...document.querySelectorAll("col")].map((col) => col.getAttribute("width")),
    ownColumn: !settings.hasAttribute("data-column"),
    settingsClasses: [...settings.classList],
  };
}

// TODO-CASE the button of the columns takes a column of its own where the last one is too narrow to hold it beside its head
test("the button of the columns takes a column of its own where the last one is too narrow to hold it beside its head", () => {
  const narrow = room(`name~300.state~${MIN_WIDTH}`);
  expect(laidOut()).toMatchObject({ width: "404", columns: ["300", "56", null], ownColumn: true });
  narrow.unmount();

  // the least width that holds the head and the button, and one pixel less: a head that does not sort, at either edge, one
  // that sorts where a finger presses it, and the only head of a row, whose left inset is wider
  const sort = { href: "/rooms", ariaSort: null };
  for (const [least, column, options] of [
    [84, "state", {}],
    [68, "state", { state: { align: "end" as const } }],
    [144, "state", { tall: true, state: { sort } }],
    [88, "name", { only: true }],
  ] as const) {
    for (const size of [least, least - 1]) {
      const shown = room(column === "name" ? `name~${size}` : `name~300.state~${size}`, options);
      expect(laidOut().ownColumn, `${column} of ${size}`).toBe(size < least);
      shown.unmount();
    }
  }

  // with columns left out the button says so in words: the width that it has counts, not that of the column at the end
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(500);
  vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
    return this.tagName === "BUTTON" ? 80 : 700;
  });
  const beside = room("name~300.state~150", { extra: true });
  expect(laidOut()).toMatchObject({ width: "450", columns: ["300", "150", null], ownColumn: false });
  beside.unmount();

  room("name~300.state~130", { extra: true });
  expect(laidOut().ownColumn).toBe(true);
});

// TODO-CASE the column at the end and the width of the table take one width for the button that says how many columns are left out
test("the column at the end and the width of the table take one width for the button that says how many columns are left out", () => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(500);
  let button = 80;
  vi.spyOn(HTMLElement.prototype, "offsetWidth", "get").mockImplementation(function (this: HTMLElement) {
    return this.tagName === "BUTTON" ? button : 700;
  });

  const plain = room("name~300.state~300", { extra: true });
  const pinned = laidOut();
  expect(pinned).toMatchObject({ width: "712", columns: ["300", "300", null], ownColumn: true });
  // its own width would override what the sum of the table leaves to the column
  expect(pinned.settingsClasses).not.toContain("w-12");
  plain.unmount();

  const withActions = room("name~300.state~300", { actions: true, extra: true });
  expect(laidOut()).toMatchObject({ width: "712", columns: ["300", "300", null, "112"] });
  withActions.unmount();

  // in large text the words take more than the usual width, and the button must not stand out of its column
  button = 184;
  room("name~300.state~300", { actions: true, extra: true });
  expect(laidOut()).toMatchObject({ width: "800", columns: ["300", "300", null, "200"] });
});

// TODO-CASE a value takes more lines in a column of a chosen width, and stays on one where the browser chooses the widths
test("a value takes more lines in a column of a chosen width, and stays on one where the browser chooses the widths", async () => {
  const value = () => screen.getByRole("cell", { name: "open" }).classList;
  const chosen = room("");
  expect(value()).toContain("whitespace-nowrap");
  expect(value()).not.toContain("whitespace-normal");
  chosen.unmount();

  room("");
  act(() => screen.getByRole("slider", { name: t("ui.columns.resize", "State") }).focus());
  await userEvent.setup().keyboard("{ArrowRight}");
  expect(value()).toContain("whitespace-normal");
  expect(value()).not.toContain("whitespace-nowrap");
});

// TODO-CASE the word of a copy in a cell of a list is not cut by its cell
test("the word of a copy in a cell of a list is not cut by its cell", () => {
  table(FOUR);

  const cell = screen.getByRole("cell", { name: "status" });
  expect(cell.classList.contains("overflow-hidden")).toBe(true);
  expect(cell.classList.contains("has-[output:not(:empty)]:overflow-visible")).toBe(true);
});

// TODO-CASE the head of the actions keeps no width of its own over two columns once a width is chosen, so a list is as wide as its widths
test("the head of the actions keeps no width of its own over two columns once a width is chosen", async () => {
  const user = userEvent.setup();
  table(FOUR, { actions: true });
  const actions = () => screen.getByRole<HTMLTableCellElement>("columnheader", { name: t("ui.actions") });
  const ownWidth = () => [...actions().classList].filter((name) => /^w-/.test(name));
  expect(actions().colSpan).toBe(1);
  expect(ownWidth()).toHaveLength(1);

  await user.click(within(actions()).getByRole("button"));
  const settings = await screen.findByRole("dialog", { name: t("ui.columns.settings") });
  await user.click(within(settings).getAllByRole("button", { name: new RegExp(`^${t("ui.columns.wider", ".*")}$`) })[0]!);

  expect(actions().colSpan).toBe(2);
  expect(ownWidth()).toEqual([]);
});
