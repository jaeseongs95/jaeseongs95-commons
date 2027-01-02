// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The search of the console: pages and records, the records chosen before, and what Enter opens while words change.
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test, vi } from "vitest";
import { forgetFound, type FinderProps, type Hit } from "../src/console/finder.js";
import { useKit } from "../src/console/kit.js";
import { t } from "../src/core/i18n.js";
import { closePage, dialog, endComposition, enterAfterComposition } from "./console-app.js";
import { FOUND, finder, openScreen } from "./console-site.js";

veridgerKind("UI");

afterEach(() => {
  vi.restoreAllMocks();
  closePage();
});

function Screen() {
  const { Page } = useKit();
  return <Page title="Items" />;
}

const hit = (id: string, title: string): Hit => ({ entity: "item", id, title, state: "OPEN" });
const kept = (): string[] => (JSON.parse(localStorage.getItem(FOUND) ?? "[]") as Hit[]).map((one) => one.id);

/** Opens the search with the keys and gives what it shows. */
async function opened(search: FinderProps["search"], options: { limit?: number; storage?: Record<string, string> } = {}) {
  const made = await openScreen("desktop", Screen, { frame: { finder: finder(search, options.limit) }, storage: options.storage });
  fireEvent.keyDown(document.body, { key: "k", ctrlKey: true });
  const box = within(await dialog(t("ui.find")));
  return { ...made, box, input: box.getByRole("combobox", { name: t("ui.find") }) };
}

// TODO-CASE the search tells that it is modal and shows the hint of the application
test("the search tells that it is modal and shows the hint of the application", async () => {
  const { input } = await opened(async () => ({ items: [], more: false }));

  expect((await dialog(t("ui.find"))).getAttribute("aria-modal")).toBe("true");
  expect(input.getAttribute("placeholder")).toBe("Type a name");
  expect(input.getAttribute("maxlength")).toBeNull();
});

// TODO-CASE Enter that only ends a composed letter opens nothing in the search, and the Enter after it opens the chosen record
test("Enter that only ends a composed letter opens nothing in the search, and the Enter after it opens the chosen record", async () => {
  const { user, sent, box, input } = await opened(async () => ({ items: [hit("ITEM-2", "The second item")], more: false }));
  await user.type(input, "second");
  await box.findByRole("option", { name: /The second item/ });

  fireEvent.keyDown(input, { key: "Enter", isComposing: true });
  endComposition(input);
  enterAfterComposition(input, 5);
  expect(screen.queryByRole("dialog"), "the search stays open").not.toBeNull();
  expect(sent).toHaveLength(0);

  enterAfterComposition(input, 60);
  await waitFor(() => expect(sent.at(-1)?.url).toContain("/items/ITEM-2"));
});

/** A search whose answer for any words but `first` is held until it is released. */
function held(first: string, answers: Record<string, Hit>) {
  let release!: () => void;
  const waiting = new Promise<void>((done) => (release = done));
  const search: FinderProps["search"] = async (words) => {
    if (words !== first) await waiting;
    return { items: [answers[words]!], more: false };
  };
  return { search, release };
}

// TODO-CASE words pasted over searched ones leave nothing of the old answer to Enter, which opens the new answer once it has come
test("words pasted over searched ones leave nothing of the old answer to Enter, which opens the new answer once it has come", async () => {
  const { search, release } = held("first", { first: hit("ITEM-1", "Found first"), second: hit("ITEM-2", "Found second") });
  const { user, sent, box, input } = await opened(search);
  await user.click(input);
  await user.paste("first");
  await box.findByRole("option", { name: /Found first/ });

  await user.keyboard("{Control>}a{/Control}");
  await user.paste("second");
  expect(box.queryByRole("option", { name: /Found first/ })).toBeNull();
  expect(box.getByRole("status").textContent).not.toBe(t("ui.nothingFound"));
  await user.keyboard("{Enter}");
  expect(sent).toHaveLength(0);

  await act(async () => release());
  await box.findByRole("option", { name: /Found second/ });
  await user.keyboard("{Enter}");
  await waitFor(() => expect(sent.at(-1)?.url).toContain("/items/ITEM-2"));
  expect(sent).toHaveLength(1);
});

// TODO-CASE a changed last letter of the searched words leaves nothing of the old answer to Enter
test("a changed last letter of the searched words leaves nothing of the old answer to Enter", async () => {
  const { search, release } = held("I-1", { "I-1": hit("ITEM-1", "The old one"), "I-2": hit("ITEM-2", "The new one") });
  const { user, sent, box, input } = await opened(search);
  await user.click(input);
  await user.paste("I-1");
  await box.findByRole("option", { name: /The old one/ });

  await user.keyboard("{Backspace}2{Enter}");
  expect(box.queryByRole("option", { name: /The old one/ })).toBeNull();
  expect(sent).toHaveLength(0);

  await act(async () => release());
  await box.findByRole("option", { name: /The new one/ });
  await user.keyboard("{Enter}");
  await waitFor(() => expect(sent.at(-1)?.url).toContain("/items/ITEM-2"));
});

// TODO-CASE the browser keeps no more of the records chosen before than the limit, and the oldest goes
test("the browser keeps no more of the records chosen before than the limit, and the oldest goes", async () => {
  const before = JSON.stringify([hit("ITEM-1", "One"), hit("ITEM-2", "Two")]);
  const { user, sent, box, input } = await opened(async () => ({ items: [hit("ITEM-3", "Three")], more: false }), { limit: 2, storage: { [FOUND]: before } });
  await user.type(input, "three");
  await user.click(await box.findByRole("option", { name: /Three/ }));

  await waitFor(() => expect(sent).toHaveLength(1));
  expect(kept()).toEqual(["ITEM-3", "ITEM-1"]);
  forgetFound(FOUND);
  expect(localStorage.getItem(FOUND)).toBeNull();
});

// TODO-CASE more records kept than the limit are read up to the limit, and a record without a page is not offered
test("more records kept than the limit are read up to the limit, and a record without a page is not offered", async () => {
  const before = JSON.stringify([{ ...hit("X-1", "Without a page"), entity: "unknown" }, hit("ITEM-1", "One"), hit("ITEM-2", "Two"), hit("ITEM-3", "Three")]);
  const { box } = await opened(async () => ({ items: [], more: false }), { limit: 3, storage: { [FOUND]: before } });

  expect(box.getByRole("option", { name: /One/ })).toBeTruthy();
  expect(box.getByRole("option", { name: /Two/ })).toBeTruthy();
  expect(box.queryByRole("option", { name: /Three/ })).toBeNull();
  expect(box.queryByRole("option", { name: /Without a page/ })).toBeNull();
});
