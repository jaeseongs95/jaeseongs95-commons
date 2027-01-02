// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The parts of lists and records that need no server: narrowing a whole list, choices by name, files and linked records.
import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import type { ReactNode } from "react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { createKit } from "../src/console/desktop/kit.js";
import { FilePreview } from "../src/console/file-preview.js";
import { FileName, shortFileName, typeName } from "../src/console/files.js";
import { KitContext } from "../src/console/kit.js";
import { choicesOf, nameFilter } from "../src/console/list.js";
import { MasterDetail } from "../src/console/master-detail.js";
import { useNarrowed, type Narrowing } from "../src/console/narrow.js";
import { NumberedText } from "../src/console/numbered-text.js";
import { t } from "../src/core/i18n.js";
import { sampleFrame } from "./console-site.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UI");

const kit = createKit(sampleFrame({ signedOut: 0, devices: [] }));
const inKit = (node: ReactNode) => show(<KitContext value={kit}>{node}</KitContext>);

beforeEach(() => texts("en"));
afterEach(() => vi.restoreAllMocks());

const names = (count: number) => Array.from({ length: count }, (_, index) => ({ name: `row ${index + 1}`, size: count - index }));
type Named = ReturnType<typeof names>[number];

function Narrowed({ count, options }: { count: number; options?: Partial<Narrowing<Named>> }) {
  const { rows, bar, none } = useNarrowed(names(count), { text: (row) => row.name, searchFrom: 9, searchLabel: "Find a row", showCount: true, ...options });
  return (
    <>
      {bar}
      <ul>
        {rows.map((row) => (
          <li key={row.name}>{row.name}</li>
        ))}
      </ul>
      {rows.length === 0 && none}
    </>
  );
}

const listed = () => screen.queryAllByRole("listitem").map((item) => item.textContent);

// TODO-CASE a list is searched from the number of rows that the application names, and a shorter one is read whole
test("a list is searched from the number of rows that the application names, and a shorter one is read whole", () => {
  const short = inKit(<Narrowed count={8} />);
  expect(screen.queryByRole("textbox", { name: "Find a row" })).toBeNull();
  short.unmount();

  inKit(<Narrowed count={9} />);
  expect(screen.getByRole("textbox", { name: "Find a row" })).toBeTruthy();
  expect(screen.getByText(t("common.rowCount", 9))).toBeTruthy();
});

// TODO-CASE a search that finds nothing offers the way back to all of the list
test("a search that finds nothing offers the way back to all of the list", async () => {
  const user = userEvent.setup();
  inKit(<Narrowed count={9} />);

  await user.type(screen.getByRole("textbox", { name: "Find a row" }), "nothing");
  expect(listed()).toEqual([]);
  await user.click(screen.getByRole("button", { name: t("common.resetFilters") }));
  expect(listed()).toHaveLength(9);
});

// TODO-CASE the chosen order sorts the rows and the list keeps no count where none is asked for
test("the chosen order sorts the rows, and a list without a count has none", async () => {
  const user = userEvent.setup();
  const order = {
    label: "Order",
    options: [
      { value: "name", label: "By name", compare: (a: Named, b: Named) => a.name.localeCompare(b.name) },
      { value: "size", label: "By size", compare: (a: Named, b: Named) => a.size - b.size },
    ],
  };
  inKit(<Narrowed count={9} options={{ order, showCount: false }} />);
  expect(listed()[0]).toBe("row 1");

  await user.selectOptions(screen.getByRole("combobox", { name: "Order" }), "size");

  expect(listed()[0]).toBe("row 9");
  expect(screen.queryByText(t("common.rowCount", 9))).toBeNull();
});

// TODO-CASE things of the same name are told apart by their ids, and one that only the address names stays a choice
test("things of the same name are told apart by their ids, and one that only the address names stays a choice", () => {
  const known: Record<string, string> = { "a:1": "Same", "a:2": "Same", "a:3": "Alone" };

  const filter = nameFilter("owner", "Owner", ["a:9"], ["a:1", "a:2", "a:3"], (id) => known[id] ?? id, (id) => id.slice(2));

  expect(filter.type === "select" && filter.options.map((option) => option.label)).toEqual([t("common.any"), "a:9", "Alone", "Same (1)", "Same (2)"]);
  expect(choicesOf(["x"], ["y"]).map((option) => option.value)).toEqual(["", "x", "y"]);
});

// TODO-CASE a long file name keeps its end, and a type is told in words
test("a long file name keeps its end, and a type is told in words", () => {
  const name = `${"a".repeat(40)}-part-000000001.log`;
  inKit(<FileName name={name} />);

  expect(screen.getByTitle(name).textContent).toBe(name);
  expect(shortFileName(name)).toHaveLength(41);
  expect(shortFileName(name).endsWith(name.slice(-16))).toBe(true);
  expect(typeName("text/plain; charset=utf-8")).toBe(t("attachment.type.text"));
  expect(typeName("image/png")).toBe(t("attachment.type.image", "PNG"));
  expect(typeName("application/x-thing")).toBe("application/x-thing");
});

// TODO-CASE a file is shown as its picture, its text or what stands for it
test("a file is shown as its picture, its text or what stands for it", () => {
  const picture = inKit(<FilePreview name="a.png" mediaType="image/png" image="/a.png" otherwise={<p>none</p>} />);
  expect(screen.getByRole("img", { name: "a.png" }).getAttribute("src")).toBe("/a.png");
  picture.unmount();

  const markdown = inKit(<FilePreview name="a.md" mediaType="text/plain" text="# Head" otherwise={<p>none</p>} />);
  expect(screen.getByRole("heading", { name: "Head" })).toBeTruthy();
  expect(screen.getByText(t("attachment.viewer.source"))).toBeTruthy();
  markdown.unmount();

  inKit(<FilePreview name="a.bin" mediaType="application/octet-stream" otherwise={<p>none</p>} />);
  expect(screen.getByText("none")).toBeTruthy();
});

// TODO-CASE a chosen row takes the place of the list on a narrow screen, with the way back
test("a chosen row takes the place of the list on a narrow screen, with the way back", () => {
  inKit(<MasterDetail chosen list={(compact) => <p>{compact ? "compact list" : "list"}</p>} label="Chosen" back={{ href: "/rows", label: "To the list" }} detail={<p>detail</p>} />);

  expect(screen.getByText("compact list").parentElement!.classList.contains("max-lg:hidden")).toBe(true);
  const part = screen.getByRole("region", { name: "Chosen" });
  expect(within(part).getByRole("link", { name: "To the list" }).getAttribute("href")).toBe("/rows");
});

// TODO-CASE a log is a stop of the Tab key only where it scrolls
test("a log is a stop of the Tab key only where it scrolls", () => {
  const stop = () => {
    const drawn = inKit(<NumberedText text="one line" label="build.log" />);
    const tabIndex = screen.getByRole("region", { name: "build.log" }).getAttribute("tabindex");
    drawn.unmount();
    return tabIndex;
  };
  expect(stop(), "it fits").toBeNull();
  vi.spyOn(Element.prototype, "scrollWidth", "get").mockReturnValue(900);
  expect(stop(), "it is wider than its box").toBe("0");
});
