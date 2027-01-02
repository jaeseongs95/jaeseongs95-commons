// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Long texts and names that show their beginning, and the way to all of them.
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { beforeEach, expect, test } from "vitest";
import { t } from "../src/core/i18n.js";
import { ClampedText } from "../src/ui/clamped-text.js";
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
