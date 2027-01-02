// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The colors of the two themes of this package, read from its style sheets: WCAG 2.2 AA for text and for what tells a control
// apart.
import { readFileSync } from "node:fs";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { classContrast, type ColorPairs, lowContrast, viewFiles, writtenColors } from "../src/testing/colors.js";

veridgerKind("UNIT");

const THEME = readFileSync("styles/theme.css", "utf8");

const SHEETS = ["theme.css", "base.css", "console.css", "console/desktop.css", "console/tablet.css", "console/phone.css"].map(
  (name) => ({ name, text: readFileSync(`styles/${name}`, "utf8") }),
);

const PAIRS: ColorPairs[] = [
  { fronts: ["ink"], backs: ["canvas", "surface", "sunken", "hover", "accent-soft", "good-soft", "warn-soft", "bad-soft", "info-soft"], least: 4.5 },
  { fronts: ["muted"], backs: ["canvas", "surface", "sunken", "hover"], least: 4.5 },
  { fronts: ["accent"], backs: ["canvas", "surface", "accent-soft"], least: 4.5 },
  { fronts: ["good"], backs: ["canvas", "surface", "good-soft"], least: 4.5 },
  { fronts: ["warn"], backs: ["canvas", "surface", "warn-soft"], least: 4.5 },
  { fronts: ["bad"], backs: ["canvas", "surface", "bad-soft"], least: 4.5 },
  { fronts: ["info"], backs: ["canvas", "surface", "info-soft"], least: 4.5 },
  { fronts: ["on-solid"], backs: ["solid"], least: 4.5 },
  { fronts: ["control", "accent"], backs: ["canvas", "surface"], least: 3 },
];

// TODO-CASE the colors of both themes give text 4.5:1 on what it stands on, and the borders of controls and the focus ring 3:1
test("the colors of both themes give text 4.5:1 on what it stands on, and the borders of controls and the focus ring 3:1", () => {
  expect(lowContrast(THEME, PAIRS)).toEqual([]);
});

// TODO-CASE every list of classes that sets a text color and a background of the theme gives them 4.5:1, light and dark
test("every list of classes that sets a text color and a background of the theme gives them 4.5:1, light and dark", () => {
  const { compared, low } = classContrast(THEME, viewFiles("src"), 4.5);

  expect(compared).toBeGreaterThan(20);
  expect(low).toEqual([]);
});

// TODO-CASE only the theme tokens hold colors: the rest of the style sheets and the views name them
test("only the theme tokens hold colors: the rest of the style sheets and the views name them", () => {
  expect(writtenColors(SHEETS, viewFiles("src"))).toEqual([]);
});

// TODO-CASE a color that is too faint, a class pair under the least and a color written out are told
test("a color that is too faint, a class pair under the least and a color written out are told", () => {
  const faint = ':root {\n  --ink: #777777;\n  --surface: #ffffff;\n}\n:root[data-theme="dark"] {\n  --ink: #ffffff;\n  --surface: #000000;\n}\n';
  const view = { name: "one.tsx", text: '<p className="bg-surface text-ink" style={{ color: "#123456" }} />' };

  expect(lowContrast(faint, [{ fronts: ["ink"], backs: ["surface"], least: 4.5 }])).toEqual(["light: ink on surface is 4.48"]);
  expect(classContrast(faint, [view], 4.5)).toEqual({ compared: 2, low: ["light: ink on surface in one.tsx"] });
  expect(writtenColors([{ name: "one.css", text: "a {\n  color: #123456;\n}\n" }], [view])).toEqual([
    "one.css: color: #123456;",
    `one.tsx: ${view.text}`,
  ]);
});
