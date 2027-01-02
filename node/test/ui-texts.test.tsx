// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Long texts and names that show their beginning, and the way to all of them.
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { beforeEach, expect, test } from "vitest";
import { t } from "../src/core/i18n.js";
import { ClampedText } from "../src/ui/clamped-text.js";
import { GuidelinesReader } from "../src/ui/guidelines-reader.js";
import { MarkdownLine } from "../src/ui/markdown.js";
import { MiddleTruncate, shortName } from "../src/ui/middle-truncate.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UNIT");

beforeEach(() => texts("en"));

const clamped = (text: string) => <ClampedText text={text} lines={4} longAfter={10} label="environment" copyLabel="copy the environment" />;

// TODO-CASE a text of more lines or characters than the limit is opened on request and copied whole
test("a text of more lines or characters than the limit is opened on request and copied whole", async () => {
  const user = userEvent.setup({ delay: null });
  const view = show(clamped("a\nb\nc\nd"));
  expect(screen.queryByRole("button")).toBeNull();
  view.rerender(clamped("x".repeat(10)));
  expect(screen.queryByRole("button")).toBeNull();
  view.rerender(clamped("a\nb\nc\nd\ne"));
  expect(screen.getByRole("button", { name: t("ui.showAll") })).toBeTruthy();

  view.rerender(clamped("x".repeat(11)));
  await user.click(screen.getByRole("button", { name: t("ui.showAll") }));
  expect(screen.getByRole("button", { name: t("ui.showLess") }).getAttribute("aria-expanded")).toBe("true");
  await user.click(screen.getByRole("button", { name: "copy the environment" }));
  await expect(navigator.clipboard.readText()).resolves.toBe("x".repeat(11));
});

// TODO-CASE a long name keeps its beginning and its end, and the whole of it is its title
test("a long name keeps its beginning and its end, and the whole of it is its title", () => {
  const view = show(<MiddleTruncate text="abcdefgh" keepEnd={3} longAfter={8} />);
  expect(screen.getByText("abcdefgh").getAttribute("title")).toBeNull();

  view.rerender(<MiddleTruncate text="abcdefghi" keepEnd={3} longAfter={8} />);

  const whole = screen.getByTitle("abcdefghi");
  expect([...whole.children].map((part) => part.textContent)).toEqual(["abcdef", "ghi"]);
  expect(shortName("abcdefgh", { keepEnd: 3, longAfter: 8 })).toBe("abcdefgh");
  expect(shortName("abcdefghi", { keepEnd: 3, longAfter: 8 })).toBe("abcde…ghi");
});

// TODO-CASE the first line of a text in a row says when more of the text follows
test("the first line of a text in a row says when more of the text follows", () => {
  const line = (text: string) => {
    const view = show(<MarkdownLine text={text} />);
    const shown = view.container.textContent;
    view.unmount();
    return shown;
  };

  expect(line("only line")).toBe("only line");
  expect(line("first line\nsecond line")).toBe("first line …");
  expect(line("a".repeat(1_001))).toBe(`${"a".repeat(1_000)} …`);
});

// TODO-CASE a name or a line that is cut never splits a character of two units, such as an emoji
test("a name or a line that is cut never splits a character of two units, such as an emoji", () => {
  const face = "\u{1F600}";
  const name = `ab${face.repeat(6)}`;
  expect(shortName(face.repeat(8), { keepEnd: 3, longAfter: 8 })).toBe(face.repeat(8));
  expect(shortName(`${face.repeat(8)}z`, { keepEnd: 3, longAfter: 8 })).toBe(`${face.repeat(5)}…${face.repeat(2)}z`);

  const view = show(<MiddleTruncate text={name} keepEnd={3} longAfter={7} />);
  expect([...screen.getByTitle(name).children].map((part) => part.textContent)).toEqual([`ab${face.repeat(3)}`, face.repeat(3)]);
  view.unmount();

  const line = show(<MarkdownLine text={`a${face.repeat(1_000)}`} />);
  expect(line.container.textContent).toBe(`a${face.repeat(999)} …`);
});

// TODO-CASE the name of a page of a long text is cut between characters, not inside one
test("the name of a page of a long text is cut between characters, not inside one", () => {
  const face = "\u{1F600}";
  const text = `# ${"a".repeat(79)}${face}bbb\n\nfirst\n\n# Second\n\nsecond\n`;
  show(<GuidelinesReader text={text} label="Guidelines" pageLabel={(page, pages) => `Page ${page} of ${pages}`} pageLength={100} />);

  expect(screen.getAllByRole("option")[0]!.textContent).toBe(`Page 1 of 2 · ${"a".repeat(79)}${face}…`);
});
