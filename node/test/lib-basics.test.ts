// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The small rules that every page takes from the library code.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { deviceOf } from "../src/core/device.js";
import { formEncoded } from "../src/core/forms.js";
import { bytes, count, firstLine, fullTime, shortTime, timeZone } from "../src/core/format.js";
import { hasText, loadTexts, locale, t } from "../src/core/i18n.js";
import { dateFormat, numberFormat } from "../src/core/intl.js";
import { href, isHttp } from "../src/core/links.js";
import { localName, shortId } from "../src/core/names.js";
import { bundles, texts } from "./texts.js";

veridgerKind("UNIT");

// every test starts with the English texts, whichever language the test before it left or whether one ran at all
beforeEach(() => texts("en"));
afterEach(() => vi.restoreAllMocks());

// TODO-CASE an iPad that calls itself a Mac gets the tablet pages unless the person chose a device
test("an iPad that calls itself a Mac gets the tablet pages unless the person chose a device", () => {
  const ipad = { userAgent: "Mozilla/5.0 (Macintosh)", maxTouchPoints: 5 };

  expect(deviceOf({ device: "desktop", deviceChosen: false }, ipad)).toBe("tablet");
  expect(deviceOf({ device: "desktop", deviceChosen: true }, ipad)).toBe("desktop");
  expect(deviceOf({ device: "desktop", deviceChosen: false }, { ...ipad, maxTouchPoints: 0 })).toBe("desktop");
  expect(deviceOf({ device: "phone", deviceChosen: false }, ipad)).toBe("phone");
});

// TODO-CASE a size is told in the largest unit that keeps it readable
test("a size is told in the largest unit that keeps it readable", () => {
  expect(bytes(0)).toBe(t("ui.bytes", 0));
  expect(bytes(1536)).toBe("1.5 KB");
  expect(bytes(5 * 1024 * 1024)).toBe("5 MB");
  expect(bytes(3 * 1024 ** 3)).toBe("3 GB");
  expect(bytes(2048 * 1024 ** 3)).toBe("2,048 GB");
  expect(count(12345)).toBe("12,345");
});

// TODO-CASE a short time names the hour today, the day this year and the year before that
test("a short time names the hour today, the day this year and the year before that", () => {
  const now = new Date(2026, 5, 15, 18, 0);
  const at = (date: Date) => shortTime(date.toISOString(), now);

  expect(at(new Date(2026, 5, 15, 9, 5))).toMatch(/9:05/);
  expect(at(new Date(2026, 0, 2, 9, 5))).toBe("Jan 2");
  expect(at(new Date(2024, 0, 2, 9, 5))).toBe("Jan 2, 2024");
  expect(fullTime(new Date(2026, 0, 2, 9, 5).toISOString())).toContain("2026");
  expect(timeZone()).not.toBe("");
});

// TODO-CASE a text takes its arguments by the rules of the server: doubled quotes, grouped numbers and plain numbers
test("a text takes its arguments by the rules of the server: doubled quotes, grouped numbers and plain numbers", async () => {
  await texts("ko");
  expect(locale()).toBe("ko");
  await texts("fr");
  expect(locale()).toBe("en");

  expect(t("no.such.key")).toBe("no.such.key");
  expect(t("it''s {0} of {1,number,#} '{x}'", 1234, 1234)).toBe("it's 1,234 of 1234 {x}");
  expect(t("[{0}{1}{2}]", null, undefined, "a")).toBe("[a]");
  expect(t("common.rowCount", 0)).toBe("0 records");
  expect(t("common.rowCount", 1)).toBe("1 record");
  expect(t("common.rowCount", 2)).toBe("2 records");
  expect(hasText("common.cancel")).toBe(true);
  expect(hasText("no.such.key")).toBe(false);
  expect(hasText("toString"), "what every object has is no text").toBe(false);
  expect(t("constructor")).toBe("constructor");
});

// TODO-CASE texts without a bundle for the language or for the fallback are refused and the loaded ones stay
test("texts without a bundle for the language or for the fallback are refused and the loaded ones stay", async () => {
  await expect(loadTexts("fr", bundles, "de")).rejects.toThrow('there is no bundle of texts for the language "de"');

  expect(locale()).toBe("en");
  expect(t("common.cancel")).toBe("Cancel");
});

// TODO-CASE an address leaves out empty parameters and only web addresses become links
test("an address leaves out empty parameters and only web addresses become links", () => {
  expect(href("/a", { b: "", c: null, d: false, e: undefined })).toBe("/a");
  expect(href("/a", { b: 0, c: "x y" })).toBe("/a?b=0&c=x+y");
  expect(href("/a", { b: ["1", "", "2"] })).toBe("/a?b=1&b=2");
  expect(isHttp("https://example.org/a")).toBe(true);
  expect(isHttp("javascript:alert(1)")).toBe(false);
  expect(isHttp("https://example.org/a b")).toBe(false);
  expect(isHttp(null)).toBe(false);
});

// TODO-CASE a form is encoded as the server reads it, a list as repeated fields and nothing as an empty text
test("a form is encoded as the server reads it, a list as repeated fields and nothing as an empty text", () => {
  expect(formEncoded({ a: ["1", "2"], b: null, c: undefined, d: true })).toBe("a=1&a=2&b=&c=&d=true");
});

// TODO-CASE a record with two names is told in the language of the texts, and a generated number by its start
test("a record with two names is told in the language of the texts, and a generated number by its start", async () => {
  expect(localName("이름", "Name")).toBe("Name");
  expect(localName("이름", null)).toBe("이름");
  expect(localName(null, null, "fallback")).toBe("fallback");
  await texts("ko");
  expect(localName("이름", "Name")).toBe("이름");

  expect(shortId("9c2e91e0-6a7c-4d2f-9a51-0f2b7c1d3e4f")).toBe("9c2e91e0");
  expect(shortId("ct_0123456789abcdef")).toBe("ct_01234");
  expect(shortId("release-check")).toBe("release-check");
});

// TODO-CASE a text without a title of its own is named by its first line with words, without the signs of Markdown
test("a text without a title of its own is named by its first line with words, without the signs of Markdown", () => {
  expect(firstLine("\n##  **Bold** `code`\nmore")).toBe("Bold code");
  expect(firstLine("\n - \n")).toBe("");
});

// TODO-CASE a formatter of dates or numbers is made once for a language and its options
test("a formatter of dates or numbers is made once for a language and its options", () => {
  const day = dateFormat("en", { month: "short", day: "numeric" });
  expect(dateFormat("en", { month: "short", day: "numeric" })).toBe(day);
  expect(dateFormat("ko", { month: "short", day: "numeric" })).not.toBe(day);
  expect(dateFormat("en", { timeStyle: "short" })).not.toBe(day);

  const whole = numberFormat("en");
  expect(numberFormat("en")).toBe(whole);
  expect(numberFormat("en", { maximumFractionDigits: 1 })).not.toBe(whole);
  expect(whole.format(1234.5678)).toBe((1234.5678).toLocaleString("en"));
});
