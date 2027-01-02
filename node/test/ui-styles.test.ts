// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Things of the style sheets of this package that a person relies on: larger text, a high contrast theme, the ring of a
// highlight, the bar of a measure, the color of a border and motion that can be turned off.
import { readFileSync } from "node:fs";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { declaredIn, lowContrast } from "../src/testing/colors.js";

veridgerKind("UNIT");

const read = (name: string) => readFileSync(`styles/${name}`, "utf8");
const theme = read("theme.css");
const base = read("base.css");
const bare = (sheet: string) => sheet.replace(/\/\*[\s\S]*?\*\//g, "");

// TODO-CASE the text sizes and line heights are in rem and the root keeps the font size of the browser
test("the text sizes and line heights are in rem and the root keeps the font size of the browser", () => {
  const sizes = [...bare(theme).matchAll(/--text-(?:xs|sm|base|md|lg|xl)(?:--line-height)?:\s*([^;]+);/g)].map((match) => match[1]!);

  expect(sizes).toHaveLength(12);
  expect(sizes.filter((size) => !/^[\d.]+rem$/.test(size))).toEqual([]);
  for (const sheet of [theme, base]) expect(bare(sheet)).not.toMatch(/font-size:\s*[\d.]+(?:px|pt)/);
});

// TODO-CASE a high contrast theme keeps the waiting bar and the progress bar
test("a high contrast theme keeps the waiting bar and the progress bar", () => {
  const forced = declaredIn(base, "@media (forced-colors: active)");
  const of = (selector: string, property: string) => forced.get(selector)?.get(property);

  for (const selector of ["#nprogress .bar", "progress"]) expect(of(selector, "forced-color-adjust"), selector).toBe("none");
  for (const selector of ["#nprogress .bar", "progress::-webkit-progress-value", "progress::-moz-progress-bar"]) {
    expect(of(selector, "background") ?? of(selector, "background-color"), selector).toBe("Highlight");
  }
});

// TODO-CASE the ring of a highlighted item and the border of a control have 3:1 on every ground, light and dark
test("the ring of a highlighted item and the border of a control have 3:1 on every ground, light and dark", () => {
  expect(lowContrast(theme, [{ fronts: ["highlight", "control"], backs: ["canvas", "surface", "sunken", "hover"], least: 3 }])).toEqual([]);
  expect(bare(base)).toMatch(/\.item-highlight\[data-highlighted]\s*\{[^}]*outline:\s*2px solid var\(--highlight\);/);
});

// TODO-CASE the filled part of a progress bar has 3:1 on its empty part and on the card, light and dark
test("the filled part of a progress bar has 3:1 on its empty part and on the card, light and dark", () => {
  expect(lowContrast(theme, [{ fronts: ["good"], backs: ["sunken", "surface"], least: 3 }])).toEqual([]);
});

// TODO-CASE with reduced motion every transition and animation ends at once
test("with reduced motion every transition and animation ends at once", () => {
  const reduced = base.slice(base.indexOf("@media (prefers-reduced-motion: reduce)"));

  expect(base).toContain("@media (prefers-reduced-motion: reduce)");
  expect(reduced).toMatch(/\*[^{]*\{[^}]*transition-duration:\s*0s\s*!important/);
  expect(reduced).toMatch(/animation-duration:\s*1ms\s*!important/);
});

// TODO-CASE a border that only the style draws has the color of a line, not that of the text
test("a border that only the style draws has the color of a line, not that of the text", () => {
  const rule = /([^{}]*)\{\s*border-color:\s*var\(--line\);\s*\}/.exec(base)![1]!;
  const selectors = rule.slice(rule.lastIndexOf("*/") + 2).split(",").map((one) => one.trim());

  expect(selectors).toEqual(expect.arrayContaining(["*", "::before", "::after"]));
});

// TODO-CASE what one family of devices needs stands in the sheet of that family, which the console sheet imports
test("what one family of devices needs stands in the sheet of that family, which the console sheet imports", () => {
  const shared = bare(read("console.css"));

  for (const device of ["desktop", "tablet", "phone"]) {
    expect(shared, device).toContain(`@import "./console/${device}.css";`);
    expect(read(`console/${device}.css`), device).toContain(`[data-device="${device}"]`);
  }
  // only the variant for touch pages names a device in the sheets that every device gets
  for (const sheet of [theme, base]) {
    expect(bare(sheet).split("\n").filter((line) => line.includes("data-device") && !line.startsWith("@custom-variant"))).toEqual([]);
  }
});
