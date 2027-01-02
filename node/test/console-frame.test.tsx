// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The frames of the console on the three devices: the menu, the subject of the pages, the account and the messages.
import { readFileSync } from "node:fs";
import { act, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, describe, expect, test, vi } from "vitest";
import { useKit } from "../src/console/kit.js";
import { currentItem } from "../src/console/nav.js";
import { t } from "../src/core/i18n.js";
import type { Device } from "../src/core/types.js";
import { closePage, dialog } from "./console-app.js";
import { GROUPS, openScreen } from "./console-site.js";

veridgerKind("UI");

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  closePage();
});

function Screen() {
  const { Page } = useKit();
  return (
    <Page title="Items">
      <p>body</p>
    </Page>
  );
}

const classes = (element: Element) => [...element.classList];

/** Opens the menu that holds the account of the person. */
async function openAccount(user: Awaited<ReturnType<typeof openScreen>>["user"], device: Device) {
  await user.click(screen.getByRole("button", { name: t(device === "phone" ? "nav.bottom.menu" : "ui.account") }));
}

// TODO-CASE an address belongs to the item of the menu with the longest path that it starts with
test("an address belongs to the item of the menu with the longest path that it starts with", () => {
  expect(currentItem(GROUPS, "/items/7?x=1")?.key).toBe("items");
  expect(currentItem(GROUPS, "/attachments/3")?.key).toBe("files");
  expect(currentItem(GROUPS, "/attachments")).toBeUndefined();
  expect(currentItem(GROUPS, "/nowhere")).toBeUndefined();
});

describe.each<Device>(["desktop", "tablet", "phone"])("on a %s", (device) => {
  // TODO-CASE the menu leads to another page
  test("the menu leads to another page", async () => {
    const { user, sent } = await openScreen(device, Screen);

    await user.click(screen.getByRole("link", { name: "Files" }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]!.url).toContain("/files");
  });

  // TODO-CASE the pages can be shown for another subject
  test("the pages can be shown for another subject", async () => {
    const { user, sent } = await openScreen(device, Screen);

    await user.click(screen.getByRole("button", { name: device === "phone" ? "Space: Alpha" : "Alpha" }));
    await user.click(await screen.findByRole("menuitem", { name: "Beta" }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]!.url).toContain("/items?space=beta");
  });

  // TODO-CASE the person signs out from the account
  test("the person signs out from the account", async () => {
    const { user, told } = await openScreen(device, Screen);

    await openAccount(user, device);
    if (device === "phone") await user.click(within(await dialog(t("nav.bottom.menu"))).getByRole("button", { name: t("nav.logout") }));
    else await user.click(await screen.findByRole("menuitem", { name: t("nav.logout") }));

    expect(told.signedOut).toBe(1);
  });

  // TODO-CASE another kind of device can be asked for
  test("another kind of device can be asked for", async () => {
    const { user, told } = await openScreen(device, Screen);

    if (device === "desktop") await user.click(screen.getByRole("button", { name: t("viewMode.label") }));
    else await openAccount(user, device);
    if (device === "phone") await user.click(screen.getByRole("button", { name: (name) => name.startsWith(t("viewMode.label")) }));
    await user.click(await screen.findByRole("menuitem", { name: t("viewMode.phone") }));

    expect(told.devices).toEqual(["phone"]);
  });

  // TODO-CASE a warning after a saved form stays until it is closed
  test("a warning after a saved form stays until it is closed", async () => {
    const { user } = await openScreen(device, Screen, { props: { flashKey: "common.copy", flashWarningKey: "common.noRows" } });
    const message = () => screen.getAllByRole("status").map((one) => one.textContent).join();

    expect(message()).toContain(t("common.copy"));
    expect(message()).toContain(t("common.noRows"));
    await user.click(screen.getByRole("button", { name: t("common.close") }));
    expect(message()).not.toContain(t("common.noRows"));
  });

  // TODO-CASE every frame of the console has the link that skips to the content, the menu, the main part and the link to the source
  test("every frame of the console has the link that skips to the content, the menu, the main part and the link to the source", async () => {
    const { user } = await openScreen(device, Screen);

    expect(screen.getByRole("link", { name: t("nav.skip") }).getAttribute("href")).toBe("#main");
    expect(screen.getByRole("main").id).toBe("main");
    expect(screen.getByRole("heading", { level: 1, name: "Items" })).toBeTruthy();
    expect(screen.getAllByRole("navigation").length).toBeGreaterThan(0);

    await openAccount(user, device);
    const source = await screen.findByRole(device === "phone" ? "link" : "menuitem", { name: (name) => name.startsWith(t("ui.source")) });
    expect(source.getAttribute("href")).toBe("https://example.org/source");
  });
});

// TODO-CASE a tablet opens the whole menu from its rail and closes it again
test("a tablet opens the whole menu from its rail and closes it again", async () => {
  const { user, sent } = await openScreen("tablet", Screen);

  await user.click(screen.getByRole("button", { name: t("nav.menu.open") }));
  const menu = await dialog(t("nav.bottom.menu"));
  await user.click(within(menu).getByRole("button", { name: t("nav.menu.close") }));
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  await user.click(screen.getByRole("button", { name: t("nav.menu.open") }));
  await user.click(within(await dialog(t("nav.bottom.menu"))).getByRole("link", { name: "Notes" }));

  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0]!.url).toContain("/notes");
});

// TODO-CASE the rail of a tablet names the group of a page of the other places
test("the rail of a tablet names the group of a page of the other places", async () => {
  await openScreen("tablet", Screen, { url: "/notes" });

  const rail = screen.getByRole("navigation", { name: t("nav.bottom.label") });
  expect(within(rail).getByRole("list", { name: "Other" })).toBeTruthy();
});

// TODO-CASE a saved message goes by itself after a while
test("a saved message goes by itself after a while", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  await openScreen("desktop", Screen, { props: { flashKey: "common.copy" } });
  const message = () => screen.getAllByRole("status").map((one) => one.textContent).join();

  expect(message()).toContain(t("common.copy"));
  await act(() => vi.advanceTimersByTimeAsync(6100));
  await waitFor(() => expect(message()).not.toContain(t("common.copy")));
});

// TODO-CASE on a tablet the name of the product is neither broken nor squeezed, the subject gives way and the bar may grow
test("on a tablet the name of the product is neither broken nor squeezed, the subject gives way and the bar may grow", async () => {
  await openScreen("tablet", Screen);

  const brand = screen.getByRole("link", { name: "Sample" });
  expect(classes(brand)).toEqual(expect.arrayContaining(["shrink-0", "whitespace-nowrap"]));
  const bar = brand.parentElement!;
  expect(classes(bar)).toEqual(expect.arrayContaining(["min-h-14", "flex-wrap"]));
  expect(classes(bar)).not.toContain("h-14");
  const subject = within(bar).getByRole("button", { name: "Alpha" });
  expect(subject.getAttribute("title")).toBe("Alpha");
  expect(classes(subject.parentElement!)).toEqual(expect.arrayContaining(["flex-1", "min-w-12"]));
});

// TODO-CASE on a phone the title of a page keeps room and the controls of the head go below it where they do not fit
test("on a phone the title of a page keeps room and the controls of the head go below it where they do not fit", async () => {
  await openScreen("phone", Screen);

  const title = screen.getByRole("heading", { level: 1 });
  expect(title.getAttribute("title")).toBe(title.textContent);
  expect(classes(title.parentElement!)).toContain("min-w-20");
  const head = title.closest("header")!;
  expect(classes(head)).toEqual(expect.arrayContaining(["min-h-14", "flex-wrap"]));
  expect(classes(head)).not.toContain("h-14");
  const subject = within(head).getByRole("button", { name: "Space: Alpha" });
  expect(classes(subject)).toContain("min-w-0");
  expect(classes(subject.parentElement!)).toEqual(expect.arrayContaining(["ml-auto", "min-w-0"]));
});

// TODO-CASE on a phone a name of the bottom bar is never broken: the bar takes another line instead, and under three names it stands at the end of the page
test("on a phone a name of the bottom bar is never broken, and under three names the bar stands at the end of the page", async () => {
  await openScreen("phone", Screen);

  const bar = screen.getByRole("navigation", { name: t("nav.bottom.label") });
  expect(classes(bar)).toContain("grid");
  expect(classes(bar).some((name) => name.startsWith("grid-cols-[repeat(auto-fit,"))).toBe(true);
  expect(classes(bar)).not.toContain("grid-flow-col");
  expect(classes(bar)).toContain("max-[11.25em]:static");
  // the two items of the bar and the button of the menu
  expect(bar.children).toHaveLength(3);
  for (const item of bar.children) {
    expect(classes(item)).toEqual(expect.arrayContaining(["min-h-14", "whitespace-nowrap"]));
    expect(classes(item)).not.toContain("h-14");
  }
  expect(classes(screen.getByRole("main"))).toContain("max-[11.25em]:pb-4");
  expect(readFileSync("styles/console/phone.css", "utf8")).toMatch(/@media \(width < 11\.25em\) \{\s*html:where\(\[data-device="phone"\]\) \{\s*scroll-padding-bottom: 0;/);
});

// TODO-CASE an item of a menu that is brought into sight stops clear of its faded end
test("an item of a menu that is brought into sight stops clear of its faded end", async () => {
  await openScreen("desktop", Screen);
  const links = within(screen.getByRole("navigation", { name: t("nav.label") })).getAllByRole("link");
  expect(links.some((link) => link.getAttribute("aria-current") === "page")).toBe(true);
  for (const link of links) expect(classes(link)).toContain("scroll-my-12");

  const { user } = await openScreen("phone", Screen);
  await user.click(screen.getByRole("button", { name: t("nav.bottom.menu") }));
  const panel = within(await dialog(t("nav.bottom.menu"))).getByRole("navigation", { name: t("nav.label") });
  const current = within(panel)
    .getAllByRole("link")
    .find((link) => link.getAttribute("aria-current") === "page")!;
  expect(classes(current)).toContain("scroll-my-12");
});

// TODO-CASE in the open menu of a phone the Tab key stays inside the menu
test("in the open menu of a phone the Tab key stays inside the menu", async () => {
  const { user } = await openScreen("phone", Screen);
  await user.click(screen.getByRole("button", { name: t("nav.bottom.menu") }));
  const menu = await dialog(t("nav.bottom.menu"));
  const reached = new Set<Element>();
  const links = within(menu).getAllByRole("link").length;

  for (let press = 0; press < 2 * (links + 10); press += 1) {
    await user.tab();
    await waitFor(() => expect(menu.contains(document.activeElement)).toBe(true));
    reached.add(document.activeElement!);
  }
  for (const link of within(menu).getAllByRole("link")) expect(reached.has(link), link.textContent ?? "").toBe(true);
});

// TODO-CASE the menu stays where it was scrolled from one page of the console to the next
test("the menu stays where it was scrolled from one page of the console to the next", async () => {
  const { user, answer } = await openScreen("desktop", Screen, { screens: { notes: Screen } });
  const menu = () => screen.getByRole("navigation", { name: t("nav.label") });
  const first = menu();
  first.scrollTop = 120;

  answer(() => ({ page: { component: "notes", url: "/notes", props: {} } }));
  await user.click(within(first).getByRole("link", { name: "Notes" }));

  await waitFor(() => expect(location.pathname).toBe("/notes"));
  expect(menu()).toBe(first);
  expect(first.scrollTop).toBe(120);
});

// TODO-CASE a page that some of its properties show without the menu stands in the frame of the entry
test("a page that some of its properties show without the menu stands in the frame of the entry", async () => {
  const Bare = Object.assign(() => <p>bare</p>, { withoutMenu: (props: object) => "alone" in props });

  await openScreen("desktop", Bare, { props: { alone: true } });

  expect(screen.queryByRole("navigation")).toBeNull();
  expect(screen.getByRole("main").id).toBe("main");
  expect(screen.getByText("Sample")).toBeTruthy();
  expect(screen.getByRole("link", { name: t("ui.source") }).getAttribute("href")).toBe("https://example.org/source");
  expect(screen.getByText(t("ui.version", "1.2.3"), { exact: false })).toBeTruthy();
});

// TODO-CASE without a storage to use the theme is still set and changed
test("without a storage to use the theme is still set and changed", async () => {
  vi.spyOn(console, "error").mockReturnValue(undefined);
  const blocked = () => {
    throw new DOMException("the storage is blocked", "SecurityError");
  };
  const { user } = await openScreen("desktop", Screen);
  vi.spyOn(Storage.prototype, "getItem").mockImplementation(blocked);
  vi.spyOn(Storage.prototype, "setItem").mockImplementation(blocked);
  vi.spyOn(Storage.prototype, "removeItem").mockImplementation(blocked);
  const choose = async (item: string) => {
    await user.click(screen.getByRole("button", { name: t("ui.account") }));
    await user.click(await screen.findByRole("menuitem", { name: item }));
  };

  await choose(t("theme.dark"));
  expect(document.documentElement.dataset.theme).toBe("dark");
  await choose(t("theme.light"));
  expect(document.documentElement.dataset.theme).toBe("light");
});
