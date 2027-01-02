// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What a test does on an open page the way a person does it: compositions, dialogs, filters, parts, rows and their menus.
// The names of the controls of the parts of this package come from its texts, which the application has loaded.
import { createEvent, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { vi } from "vitest";
import { t } from "../core/i18n.js";
import { type Opened, settled } from "./harness.js";

// An Enter just after a composition is told by the times of the two events, so both get times of their own: the time that the
// runner takes between them says nothing.
const COMPOSED_AT = 1_000;
function at(event: Event, time: number): Event {
  Object.defineProperty(event, "timeStamp", { value: time });
  return event;
}

/** A composition of an input method that ends in `field`. */
export const endComposition = (field: Element) => fireEvent(field, at(createEvent.compositionEnd(field), COMPOSED_AT));

/** Enter in `field`, `after` milliseconds after the composition that ended there; false when it was held back. */
export const enterAfterComposition = (field: Element, after: number) =>
  fireEvent(field, at(createEvent.keyDown(field, { key: "Enter" }), COMPOSED_AT + after));

/** The dialog that is open, by its name. */
export const dialog = (name?: string | RegExp) => screen.findByRole("dialog", name === undefined ? undefined : { name });

/** The button of a filter of several values: its name stands on it, alone or before what is chosen. */
export const severalFilter = (name: string, scope: Pick<typeof screen, "getByRole"> = screen) =>
  scope.getByRole("button", { name: new RegExp(`^${name}(:|$)`) });

/** Opens the list of such a filter, presses the choices with these words in their order and closes the list again. */
export async function choose(user: Opened["user"], filter: HTMLElement, ...words: string[]) {
  await user.click(filter);
  const list = await screen.findByRole("menu");
  // the choice without a value ("any") is a plain item of the list, the others have a mark
  for (const word of words)
    await user.click(within(list).getByRole(word === t("common.any") ? "menuitem" : "menuitemcheckbox", { name: word }));
  await user.keyboard("{Escape}");
  await waitFor(() => {
    if (screen.queryByRole("menu")) throw new Error("the list of choices is still open");
  });
}

/** Opens a part of a page by the tab with its name. */
export async function openPart(user: Opened["user"], name: string): Promise<HTMLElement> {
  await user.click(screen.getByRole("tab", { name: new RegExp(`^${name}`) }));
  const part = await screen.findByRole("tabpanel", { name: new RegExp(`^${name}`) });
  // the part before it leaves in the next frame; the parts inside this one, or the one around it, stay
  await waitFor(() => {
    if (screen.getAllByRole("tabpanel").some((other) => other !== part && !other.contains(part) && !part.contains(other)))
      throw new Error("the part before it is still there");
  });
  return part;
}

/** A named text or list inside a part, by the tab inside the part with its name when the part has several of them. */
export async function openText(user: Opened["user"], name: string): Promise<HTMLElement> {
  const main = screen.getByRole("main");
  const tab = within(main).queryAllByRole("tab", { name: new RegExp(`^${name}`) }).at(-1);
  if (tab && tab.getAttribute("aria-selected") !== "true") await user.click(tab);
  return within(main).findByRole("region", { name });
}

/** Everything `scope` holds behind its tabs: each tab is opened in turn, and what it showed is gathered. */
export async function allTabs(user: Opened["user"], scope: HTMLElement): Promise<{ text: string; hrefs: (string | null)[] }> {
  let text = scope.textContent ?? "";
  const hrefs = within(scope).queryAllByRole("link").map((link) => link.getAttribute("href"));
  for (const tab of within(scope).queryAllByRole("tab")) {
    await user.click(tab);
    text += scope.textContent ?? "";
    hrefs.push(...within(scope).queryAllByRole("link").map((link) => link.getAttribute("href")));
  }
  return { text, hrefs };
}

/** Opens what belongs to a record by the button with its name, which leads to a popup. */
export async function openPanel(user: Opened["user"], name: string): Promise<HTMLElement> {
  await user.click(screen.getByRole("button", { name: new RegExp(`^${name}`) }));
  return dialog(name);
}

export async function closeDialog(user: Opened["user"]): Promise<void> {
  await user.keyboard("{Escape}");
  await waitFor(() => {
    if (screen.queryByRole("dialog")) throw new Error("the dialog is still open");
  });
}

/** Opens a row of a list that leads to a popup, by the name of the row. */
export async function openRow(user: Opened["user"], name: string | RegExp): Promise<HTMLElement> {
  const button = screen
    .getAllByRole("button", { name })
    .find((one) => one.getAttribute("aria-haspopup") === "dialog" && one.closest("tr, li"));
  if (!button) throw new Error(`there is no row ${name} that opens a popup`);
  await user.click(button);
  return screen.findByRole("dialog");
}

/** The action of the head of the page, which stands on the page or in its menu. */
export async function headAction(user: Opened["user"], name: string) {
  const button = screen.queryByRole("button", { name });
  if (button) return user.click(button);
  await user.click(screen.getAllByRole("button", { name: t("ui.more") })[0]!);
  await user.click(await screen.findByRole("menuitem", { name }));
}

/** Takes the first action named `name` in `scope`: a button of its own when it is the only one, else an item of the first menu. */
export async function takeAction(user: Opened["user"], scope: HTMLElement, name: string) {
  const [direct] = within(scope).queryAllByRole("button", { name });
  if (direct) return user.click(direct);
  await user.click(within(scope).getAllByRole("button", { name: t("ui.more") })[0]!);
  await user.click(await screen.findByRole("menuitem", { name }));
}

/** The row that holds `text`. */
export function rowOf(text: string): HTMLElement {
  const row = screen.getAllByRole("row").find((one) => within(one).queryByText(text, { exact: true }));
  if (!row) throw new Error(`there is no row with ${text}`);
  return row;
}

/** Opens the menu of the row that holds `text`. */
export async function rowMenu(user: Opened["user"], text: string) {
  await user.click(within(rowOf(text)).getByRole("button", { name: t("ui.more") }));
}

/** Opens the menu of the row that holds `text` and takes one of its actions. */
export async function rowAction(user: Opened["user"], text: string, action: string) {
  await takeAction(user, rowOf(text), action);
}

/** Closes a dialog with typed input and discards it. */
export async function discardDialog(user: Opened["user"], box: HTMLElement): Promise<void> {
  await settled();
  await user.click(within(box).getByRole("button", { name: t("common.close") }));
  await user.click(await screen.findByRole("button", { name: t("modal.dirtyDiscard") }));
  await waitFor(() => {
    if (screen.queryByRole("dialog")) throw new Error("the dialog is still open");
  });
}

/** Lays a list out as a browser would: each shown column takes 100 pixels and the box of a table has 500. */
export function columnsOfAHundredPixels(): void {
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
