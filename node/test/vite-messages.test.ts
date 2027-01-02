// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts that the build puts together from JSON files and Java bundles.
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, beforeEach, expect, test } from "vitest";
import { messages, PACKAGE_TEXTS, parseProperties, type MessagesOptions } from "../src/vite/messages.js";

veridgerKind("UNIT");

let folder: string;
beforeEach(() => {
  folder = mkdtempSync(join(tmpdir(), "commons-web-messages-"));
});
afterEach(() => rmSync(folder, { recursive: true, force: true }));

function write(path: string, content: string | object) {
  mkdirSync(join(folder, path, ".."), { recursive: true });
  writeFileSync(join(folder, path), typeof content === "string" ? content : JSON.stringify(content));
}

const LANGUAGES = { en: "", ko: "_ko" };

function textsOf(options: Omit<MessagesOptions, "languages">, language: string): Record<string, string> {
  const plugin = messages({ ...options, languages: LANGUAGES });
  (plugin.configResolved as unknown as (config: { root: string }) => void)({ root: folder });
  const source = (plugin.load as unknown as (id: string) => string)(`\0virtual:messages/${language}`);
  return JSON.parse(source.slice("export default ".length, -1)) as Record<string, string>;
}

// TODO-CASE a message bundle is read with its comments, continued lines and escapes
test("a message bundle is read with its comments, continued lines and escapes", () => {
  const text = "# c\n! c\n\nplain=one\nspaced : two\r\njoined=a\\\n   b\nescaped\\ key=x\\ny\\u0041\\t";

  expect(parseProperties(text)).toEqual({ plain: "one", spaced: "two", joined: "ab", "escaped key": "x\nyA\t" });
});

// TODO-CASE a comment never goes on to the next line, and a line goes on only after an odd number of backslashes
test("a comment never goes on to the next line, and a line goes on only after an odd number of backslashes", () => {
  const text = [
    "# a comment that ends in a backslash \\",
    "first=one",
    "  ! another one \\",
    "second=two",
    "even=three\\\\",
    "third=four",
    "odd=five\\\\\\",
    "  \t\f six",
    "kept=seven \\",
    "#eight",
    "last=nine\\",
  ].join("\n");

  expect(parseProperties(text)).toEqual({
    first: "one", second: "two", even: "three\\", third: "four", odd: "five\\six", kept: "seven #eight", last: "nine",
  });
});

// TODO-CASE a form feed is white space and an escape, a key without a separator has an empty value and a broken unicode escape fails
test("a form feed is white space and an escape, a key without a separator has an empty value and a broken unicode escape fails", () => {
  const text = "\fled\f=a\\fb\nbare\ncolon:=x\nspaces   y  \n=nameless";

  expect(parseProperties(text)).toEqual({ led: "a\fb", bare: "", colon: "=x", spaces: "y  ", "": "nameless" });
  expect(() => parseProperties("broken=\\u12")).toThrow("malformed");
});

// TODO-CASE the texts of a language are the page texts and the bundle of its suffix together
test("the texts of a language are the page texts and the bundle of its suffix together", () => {
  write("pages/en.json", { title: "Title" });
  write("pages/ko.json", { title: "제목" });
  write("server/texts.properties", "refused=Refused");
  write("server/texts_ko.properties", "refused=거절");
  const options = { pageTexts: ["pages"], bundles: ["server/texts"] };

  expect(textsOf(options, "en")).toEqual({ title: "Title", refused: "Refused" });
  expect(textsOf(options, "ko")).toEqual({ title: "제목", refused: "거절" });
  expect(() => textsOf(options, "fr")).toThrow("no such language");
});

// TODO-CASE a key that stands in two sources fails the build
test("a key that stands in two sources fails the build", () => {
  write("pages/en.json", { title: "Title" });
  write("pages/ko.json", { title: "제목" });
  write("more/en.json", { title: "Other" });
  write("more/ko.json", { title: "다른" });
  write("texts.properties", "title=Third");
  write("texts_ko.properties", "title=셋째");

  expect(() => textsOf({ pageTexts: ["pages", "more"], bundles: [] }, "en")).toThrow("two sources: title");
  expect(() => textsOf({ pageTexts: ["pages"], bundles: ["texts"] }, "ko")).toThrow("two sources: title");
});

// TODO-CASE a page text that only one language has fails the build of every language
test("a page text that only one language has fails the build of every language", () => {
  write("pages/en.json", { title: "Title", only: "English" });
  write("pages/ko.json", { title: "제목" });

  expect(() => textsOf({ pageTexts: ["pages"], bundles: [] }, "en")).toThrow("pages/ko.json lacks keys that another language has: only");
  expect(() => textsOf({ pageTexts: ["pages"], bundles: [] }, "ko")).toThrow("only");
});

// TODO-CASE the texts of the package and those of an application give every key of both
test("the texts of the package and those of an application give every key of both", () => {
  write("pages/en.json", { "application.title": "Title" });
  write("pages/ko.json", { "application.title": "제목" });

  for (const language of ["en", "ko"]) {
    const own = JSON.parse(readFileSync(join(PACKAGE_TEXTS, `${language}.json`), "utf8")) as Record<string, string>;
    const all = textsOf({ pageTexts: [PACKAGE_TEXTS, "pages"], bundles: [] }, language);

    expect(Object.keys(own).length).toBeGreaterThan(0);
    expect(Object.keys(all).sort()).toEqual([...Object.keys(own), "application.title"].sort());
  }
});
