// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A list that the server divides, on the three devices: its filters, its pager, the rows of a page and what a write from it sends.
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, describe, expect, test, vi } from "vitest";
import { useKit } from "../src/console/kit.js";
import { ListPager } from "../src/console/common.js";
import { EmptyList } from "../src/console/list.js";
import { t } from "../src/core/i18n.js";
import type { Device, Paging } from "../src/core/types.js";
import { useProps } from "../src/inertia/props.js";
import { postOnce } from "../src/inertia/requests.js";
import { closePage, dialog, endComposition, enterAfterComposition, held, ROWS_COOKIE } from "./console-app.js";
import { openScreen } from "./console-site.js";

veridgerKind("UI");

afterEach(() => {
  vi.restoreAllMocks();
  closePage();
});

type Item = { id: string; title: string };
interface Props {
  items?: Item[];
  q?: string | null;
  status?: string | null;
  from?: string | null;
  paging?: Paging;
}

const PAGING: Paging = { number: 1, limit: 10, firstHref: null, previousHref: null, nextHref: "/items?cursor=next" };
const ITEMS: Item[] = [
  { id: "ITEM-1", title: "First" },
  { id: "ITEM-2", title: "Second" },
];

function List() {
  const { Page, Filters, Records, Pager } = useKit();
  const { items = ITEMS, q = null, status = null, from = null, paging = PAGING } = useProps<Props>();
  return (
    <Page title="Items">
      <Filters
        path="/items"
        search={{ name: "q", label: "Search items", value: q }}
        filters={[
          {
            type: "select",
            multiple: true,
            name: "status",
            label: "Status",
            value: status,
            options: [
              { value: "", label: "Any" },
              { value: "OPEN", label: "Open" },
              { value: "DONE", label: "Done" },
            ],
          },
          {
            type: "dates",
            name: "dates",
            label: "Date range",
            field: null,
            fields: [
              { value: "created", label: "Registered" },
              { value: "updated", label: "Changed" },
            ],
            from,
            to: null,
          },
        ]}
      />
      <Records
        paged
        name="items"
        label="Items"
        rows={items}
        rowKey={(row) => row.id}
        columns={[
          { key: "id", header: "ID", cell: (row) => row.id },
          { key: "title", header: "Title", main: true, cell: (row) => row.title },
        ]}
        item={(row) => ({ title: row.title })}
        actions={(row) => [{ label: "Close item", onSelect: () => void postOnce("/items/close", { id: row.id }) }]}
        empty={<EmptyList filtered={!!(q || status || from)} resetHref="/items" />}
      />
      <Pager paging={paging} shown={items.length} sizes={[10, 25, 50]} />
    </Page>
  );
}

/** The address that a request asked for. */
const address = (url: string) => new URL(url, "http://console.test").searchParams;
/** The button of a filter of several values, by its name alone or with what is chosen. */
const several = (name: string, scope: Pick<typeof screen, "getByRole"> = screen) => scope.getByRole("button", { name: new RegExp(`^${name}(:|$)`) });
const filterSheet = () => screen.getByRole("button", { name: (name) => name.startsWith(t("ui.filters")) });

type User = Awaited<ReturnType<typeof openScreen>>["user"];

/** Opens the list of a filter, presses the choices in their order and closes it again. */
async function choose(user: User, filter: HTMLElement, ...words: string[]) {
  await user.click(filter);
  const list = await screen.findByRole("menu");
  for (const word of words) await user.click(within(list).getByRole("menuitemcheckbox", { name: word }));
  await user.keyboard("{Escape}");
  await waitFor(() => expect(screen.queryByRole("menu")).toBeNull());
}

describe.each<Device>(["desktop", "tablet", "phone"])("on a %s", (device) => {
  // TODO-CASE a list that the filters emptied offers to reset them, and one without records does not
  test("a list that the filters emptied offers to reset them, and one without records does not", async () => {
    await openScreen(device, List, { props: { items: [], status: "OPEN" } });
    expect(screen.getByText(t("common.noMatch"))).toBeTruthy();
    expect(screen.getByRole("link", { name: t("common.resetFilters") })).toBeTruthy();

    await openScreen(device, List, { props: { items: [] } });
    expect(screen.getByText(t("common.noRows"))).toBeTruthy();
    expect(screen.queryByRole("link", { name: t("common.resetFilters") })).toBeNull();
  });

  // TODO-CASE another number of rows starts from the first page, and the next page is a link
  test("another number of rows starts from the first page, and the next page is a link", async () => {
    const { user, sent } = await openScreen(device, List, { url: "/items?cursor=old" });

    expect(screen.getByRole("link", { name: t("paging.next") }).getAttribute("href")).toContain("cursor=");
    expect(screen.getByRole("button", { name: t("paging.previous") })).toHaveProperty("disabled", true);
    await user.selectOptions(screen.getByRole("combobox", { name: t("paging.size") }), "25");

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]!.url).toContain("limit=25");
    expect(sent[0]!.url).not.toContain("cursor");
  });
});

// TODO-CASE a chosen number of rows is kept and told to the server
test("a chosen number of rows is kept and told to the server", async () => {
  const { user, sent } = await openScreen("desktop", List);

  await user.selectOptions(screen.getByRole("combobox", { name: t("paging.size") }), "50");

  expect(localStorage.getItem("sample.rows")).toBe("50");
  expect(document.cookie).toContain(`${ROWS_COOKIE}=50`);
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0]!.url).toContain("limit=50");
});

// TODO-CASE with no choice the server is told the rows that the window shows, and the list is not asked for again
test("with no choice the server is told the rows that the window shows, and the list is not asked for again", async () => {
  // rows of 40 pixels from 200 pixels down, in the window of 768: twelve fit, so the size is ten
  vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(function (this: HTMLElement) {
    return new DOMRect(0, 200, 800, this.tagName === "TR" ? 40 : 0);
  });

  const { sent } = await openScreen("desktop", List);

  await waitFor(() => expect(document.cookie).toContain(`${ROWS_COOKIE}=fit-10`));
  expect(sent).toHaveLength(0);
});

// TODO-CASE a filter that is on says its name beside its value
test("a filter that is on says its name beside its value", async () => {
  await openScreen("desktop", List, { props: { status: "OPEN" } });

  expect(several("Status").textContent).toContain("Status: Open");
});

// TODO-CASE a range of dates is applied from its popover with the chosen kind of date
test("a range of dates is applied from its popover with the chosen kind of date", async () => {
  const { user, sent } = await openScreen("desktop", List);

  await user.click(screen.getByRole("button", { name: "Date range" }));
  const popover = await screen.findByRole("dialog", { name: "Date range" });
  await user.type(within(popover).getByLabelText(t("dates.from")), "2026-01-02");
  await user.selectOptions(within(popover).getByRole("combobox", { name: t("dates.field") }), "updated");
  await user.click(within(popover).getByRole("button", { name: t("ui.apply") }));

  await waitFor(() => expect(sent).toHaveLength(1));
  expect(address(sent[0]!.url).get("dateFrom")).toBe("2026-01-02");
  expect(address(sent[0]!.url).get("dateField")).toBe("updated");
  expect(address(sent[0]!.url).get("dateZone")).toBeTruthy();
});

// TODO-CASE an applied filter can be reset, and a search is cleared with its button
test("an applied filter can be reset, and a search is cleared with its button", async () => {
  const { user, sent } = await openScreen("desktop", List, { props: { q: "word", status: "OPEN", from: "2026-01-01" } });

  await user.click(screen.getByRole("button", { name: t("ui.clearSearch") }));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(address(sent[0]!.url).has("q")).toBe(false);
  await user.click(screen.getByRole("button", { name: t("common.resetFilters") }));
  await waitFor(() => expect(sent).toHaveLength(2));
  expect(address(sent[1]!.url).has("status")).toBe(false);
  expect(address(sent[1]!.url).has("dateFrom")).toBe(false);
});

// TODO-CASE choosing in the filter sheet of a phone sends nothing until it is applied
test("choosing in the filter sheet of a phone sends nothing until it is applied", async () => {
  const { user, sent } = await openScreen("phone", List);

  await user.click(filterSheet());
  const sheet = await dialog(t("ui.filters"));
  await choose(user, several("Status", within(sheet)), "Open");
  await choose(user, several("Status", within(sheet)), "Open", "Done");
  expect(sent).toHaveLength(0);
  await user.click(within(sheet).getByRole("button", { name: t("ui.apply") }));

  await waitFor(() => expect(sent).toHaveLength(1));
  expect(address(sent[0]!.url).getAll("status")).toEqual(["DONE"]);
});

// TODO-CASE a filter applied in the sheet of a phone is told above the list too
test("a filter applied in the sheet of a phone is told above the list too", async () => {
  const { user, answer } = await openScreen("phone", List);
  answer((request) => ({ page: { component: "screen", url: request.url, props: { status: "OPEN" } } }));

  await user.click(filterSheet());
  const sheet = await dialog(t("ui.filters"));
  await choose(user, several("Status", within(sheet)), "Open");
  await user.click(within(sheet).getByRole("button", { name: t("ui.apply") }));

  expect(await screen.findByText("Status: Open")).toBeTruthy();
  expect(filterSheet().textContent).toContain("1");
  expect(screen.getByRole("button", { name: t("common.resetFilters") })).toBeTruthy();
});

// TODO-CASE a filter keeps the old rows until the answer is there, and keeps what is typed beside it and the focus
test("a filter keeps the old rows until the answer is there, and keeps what is typed and the focus", async () => {
  const { user, sent, answer } = await openScreen("desktop", List);
  const rows = held();
  answer(() => rows.reply);
  const search = screen.getByRole<HTMLInputElement>("textbox", { name: "Search items" });

  await user.type(search, "word{Enter}");
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(screen.getByRole("table").textContent).toContain("Second");

  rows.release({ page: { component: "screen", url: "/items?q=word", props: { q: "word", items: [ITEMS[0]] } } });
  await waitFor(() => expect(screen.getByRole("table").textContent).not.toContain("Second"));
  expect(document.activeElement).toBe(search);
  expect(search.selectionStart).toBe("word".length);
});

// TODO-CASE an answer that comes after that of a later request changes nothing
test("an answer that comes after that of a later request changes nothing", async () => {
  const { user, sent, answer, answered } = await openScreen("desktop", List);
  const slow = held();
  const page = (status: string, url: string) => ({ page: { component: "screen", url, props: { status } } });
  answer((request) => (request.url.includes("status=DONE") ? page("DONE", request.url) : slow.reply));

  await choose(user, several("Status"), "Open");
  await waitFor(() => expect(sent).toHaveLength(1));
  await choose(user, several("Status"), "Open", "Done");
  await waitFor(() => expect(location.search).toContain("status=DONE"));
  await act(async () => slow.release(page("OPEN", "/items?status=OPEN")));
  await answered();

  expect(several("Status").textContent).toBe("Status: Done");
  expect(location.search).not.toContain("status=OPEN");
});

// TODO-CASE Enter that only ends a composed letter does not search, and the Enter after it searches once
test("Enter that only ends a composed letter does not search, and the Enter after it searches once", async () => {
  const { sent } = await openScreen("desktop", List);
  const box = screen.getByRole<HTMLInputElement>("textbox", { name: "Search items" });
  fireEvent.change(box, { target: { value: "한글" } });

  expect(fireEvent.keyDown(box, { key: "Enter", isComposing: true }), "while composing").toBe(false);
  endComposition(box);
  expect(enterAfterComposition(box, 5), "Safari, after the composition has ended").toBe(false);
  expect(sent).toHaveLength(0);

  enterAfterComposition(box, 60);
  fireEvent.submit(box.closest("form")!);
  await waitFor(() => expect(sent).toHaveLength(1));
});

// TODO-CASE Enter that only ends a composed letter does not apply the filters of a phone
test("Enter that only ends a composed letter does not apply the filters of a phone", async () => {
  const { user, sent } = await openScreen("phone", List);
  await user.click(filterSheet());
  const field = (await dialog(t("ui.filters"))).querySelector<HTMLElement>("form input, form select")!;

  expect(fireEvent.keyDown(field, { key: "Enter", isComposing: true })).toBe(false);
  endComposition(field);
  expect(enterAfterComposition(field, 5)).toBe(false);
  expect(enterAfterComposition(field, 60)).toBe(true);
  expect(sent).toHaveLength(0);
});

// TODO-CASE an action of a row that is pressed twice while it is on its way is sent once
test("an action of a row that is pressed twice while it is on its way is sent once", async () => {
  const { user, sent, answer } = await openScreen("desktop", List, { props: { items: [ITEMS[0]] } });
  const write = held();
  answer(() => write.reply);
  // a row with one action has it as a button of its own
  const press = () => user.click(within(screen.getByRole("table")).getByRole("button", { name: "Close item" }));
  const page = { page: { component: "screen", url: "/items", props: { items: [ITEMS[0]] } } };

  await press();
  await waitFor(() => expect(sent).toHaveLength(1));
  await press();
  expect(sent).toHaveLength(1);

  // once it ended, it can be sent again
  await act(async () => write.release(page));
  answer(() => page);
  await press();
  await waitFor(() => expect(sent).toHaveLength(2));
});

/** An empty page of a list, with the ways back that the server gave. */
function PastTheEnd() {
  const { paging = PAGING } = useProps<Props>();
  return <ListPager paging={paging} shown={0} sizes={[10, 25, 50]} />;
}

// TODO-CASE an empty page offers the page before, else the first page, and nothing where there is no way back
test("an empty page offers the page before, else the first page, and nothing where there is no way back", async () => {
  const empty = { number: 2, limit: 10, firstHref: "/items?limit=10", previousHref: "/items?before=b", nextHref: null };

  await openScreen("desktop", PastTheEnd, { props: { paging: empty } });
  expect(screen.getByRole("link", { name: t("paging.previous") }).getAttribute("href")).toContain("before=b");
  expect(screen.queryByRole("link", { name: t("paging.first") })).toBeNull();

  await openScreen("desktop", PastTheEnd, { props: { paging: { ...empty, previousHref: null } } });
  expect(screen.getByRole("link", { name: t("paging.first") }).getAttribute("href")).toContain("limit=10");
  expect(screen.queryByRole("link", { name: t("paging.previous") })).toBeNull();

  await openScreen("desktop", PastTheEnd, { props: { paging: { ...empty, firstHref: null, previousHref: null } } });
  expect(screen.queryByRole("link", { name: t("paging.first") })).toBeNull();
  expect(screen.queryByRole("link", { name: t("paging.previous") })).toBeNull();
});
