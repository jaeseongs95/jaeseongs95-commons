// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A long text cut into pages.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { pagesOf } from "../src/ui/guidelines-reader.js";

veridgerKind("UNIT");

const fences = (page: string) => page.split("\n").filter((line) => /^\s*(?:[-+*] |\d+\. )?(?:```|~~~)/.test(line)).length;

// TODO-CASE a page never ends inside a block of code, also one that is indented as the content of an item of a list
test.each([
  ["at the margin", "```\na\n\nb\n```"],
  ["in a numbered item", "1. item\n\n    ```\n    a\n\n    # b\n    ```"],
  ["in an item of a list inside a list", "- outer\n  - inner\n\n      ~~~\n      a\n\n      b\n      ~~~"],
  ["on the line of the marker", "- ```\n  a\n\n  b\n  ```"],
  ["after a line of a paragraph that goes on", "1. item that\ngoes on\n\n    ```\n    a\n\n    b\n    ```"],
])("a page never ends inside a block of code %s", (_, text) => {
  const pages = pagesOf(text, 4);

  expect(pages.map((page) => fences(page) % 2)).toEqual(pages.map(() => 0));
  expect(pages.join("")).toBe(`${text}\n`);
});

// TODO-CASE a block of code that an item leaves open ends with the item, and the text after it is cut again
test("a block of code that an item leaves open ends with the item, and the text after it is cut again", () => {
  expect(pagesOf("- ```\n  a\nafter\n\nnext", 4)).toEqual(["- ```\n  a\nafter\n\n", "next\n"]);
});

// TODO-CASE blocks share a page up to the length of a page, and a heading starts the next one early
test("blocks share a page up to the length of a page, and a heading starts the next one early", () => {
  expect(pagesOf("aaaa\n\nbbbb\n\ncccc", 12)).toEqual(["aaaa\n\nbbbb\n\n", "cccc\n"]);
  expect(pagesOf("aaaaaaaaaaaa\n# head\nb", 24)).toEqual(["aaaaaaaaaaaa\n", "# head\nb\n"]);
});
