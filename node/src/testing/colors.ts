// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The colors of the two themes, read from a style sheet: the tokens as it declares them, their contrast after WCAG 2.2, and
// what a sheet or a view says beside them. The sheet and the views are the ones of the caller.
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

export const THEMES = ["light", "dark"] as const;
export type Theme = (typeof THEMES)[number];

/** A file by its name and its text. */
export interface Source {
  name: string;
  text: string;
}

/** Every `.tsx` file below `folder`. */
export const viewFiles = (folder: string): Source[] =>
  readdirSync(folder, { withFileTypes: true }).flatMap((entry) => {
    const path = join(folder, entry.name);
    if (entry.isDirectory()) return viewFiles(path);
    return path.endsWith(".tsx") ? [{ name: path, text: readFileSync(path, "utf8") }] : [];
  });

const withoutComments = (sheet: string) => sheet.replace(/\/\*[\s\S]*?\*\//g, "");

export type Tokens = ((name: string) => string) & { has: (name: string) => boolean };

/** The color tokens that `:root` declares for the light theme, or `:root[data-theme="dark"]` for the dark one. */
export function tokens(sheet: string, theme: Theme): Tokens {
  const block = theme === "light" ? /^:root\s*\{([^}]*)\}/m.exec(sheet) : /^:root\[data-theme="dark"\]\s*\{([^}]*)\}/m.exec(sheet);
  const found = new Map([...(block?.[1] ?? "").matchAll(/--([\w-]+):\s*(#[0-9a-fA-F]{6})\s*;/g)].map((match) => [match[1]!, match[2]!]));
  const color = (name: string): string => {
    const value = found.get(name);
    if (!value) throw new Error(`the ${theme} theme has no color ${name}`);
    return value;
  };
  return Object.assign(color, { has: (name: string) => found.has(name) });
}

function luminance(color: string): number {
  const [red, green, blue] = [1, 3, 5].map((at) => {
    const channel = parseInt(color.slice(at, at + 2), 16) / 255;
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * red! + 0.7152 * green! + 0.0722 * blue!;
}

/** The contrast of two colors written as `#rrggbb`. */
export function contrast(one: string, other: string): number {
  const [light, dark] = [luminance(one), luminance(other)].sort((a, b) => b - a);
  return (light! + 0.05) / (dark! + 0.05);
}

/** The color tokens `fronts` have at least `least` to 1 on each of the tokens `backs`. */
export interface ColorPairs {
  fronts: readonly string[];
  backs: readonly string[];
  least: number;
}

/** The pairs of the sheet that are lower than they may be, in both themes; empty when all hold. */
export function lowContrast(sheet: string, pairs: readonly ColorPairs[]): string[] {
  return THEMES.flatMap((theme) => {
    const color = tokens(sheet, theme);
    return pairs.flatMap(({ fronts, backs, least }) =>
      fronts.flatMap((front) =>
        backs.flatMap((back) => {
          const ratio = contrast(color(front), color(back));
          return ratio < least ? [`${theme}: ${front} on ${back} is ${ratio.toFixed(2)}`] : [];
        }),
      ),
    );
  });
}

/**
 * Looks at every list of classes in the views that names a text color and a background of the theme. `compared` tells how
 * many pairs were looked at, so that a test can tell that it looked at any; `low` those under `least` to 1.
 */
export function classContrast(sheet: string, views: readonly Source[], least: number): { compared: number; low: string[] } {
  const low: string[] = [];
  let compared = 0;
  const themes = THEMES.map((theme) => ({ theme, color: tokens(sheet, theme) }));
  for (const { name, text } of views) {
    for (const [, classes] of text.matchAll(/"([^"\n]*)"/g)) {
      const words = classes!.split(/\s+/);
      for (const { theme, color } of themes) {
        const named = (start: string) =>
          words.map((word) => (word.startsWith(start) ? word.slice(start.length) : "")).filter((token) => color.has(token));
        for (const back of named("bg-")) {
          for (const front of named("text-")) {
            compared += 1;
            if (contrast(color(front), color(back)) < least) low.push(`${theme}: ${front} on ${back} in ${name}`);
          }
        }
      }
    }
  }
  return { compared, low };
}

/**
 * The colors that are written out where a token belongs: a line of a sheet that is not the declaration of a token, and a
 * class or a style of a view. Shadows have their own tokens and are left out.
 */
export function writtenColors(sheets: readonly Source[], views: readonly Source[]): string[] {
  const literal = /#[0-9a-fA-F]{3,8}\b|\b(?:rgb|rgba|hsl|hsla|oklch|oklab)\(/;
  const inView = /(?:bg|text|border|fill|stroke|ring|outline)-\[(?:#|rgb|hsl|oklch)|(?:color|background|backgroundColor):\s*["'](?:#|rgb|hsl)/;
  const found = (source: Source, text: string, written: (line: string) => boolean) =>
    text
      .split("\n")
      .filter(written)
      .map((line) => `${source.name}: ${line.trim()}`);
  return [
    ...sheets.flatMap((sheet) =>
      found(
        sheet,
        withoutComments(sheet.text),
        (line) => literal.test(line) && !line.includes("--shadow") && !/^\s*--[\w-]+:\s*#[0-9a-fA-F]+;\s*$/.test(line),
      ),
    ),
    ...views.flatMap((view) => found(view, view.text, (line) => inView.test(line))),
  ];
}

/**
 * What the sheet declares for each selector inside the blocks of a media query, such as `@media (forced-colors: active)`,
 * wherever they stand and however its rules are grouped and ordered. A later declaration of a property wins, as in the browser.
 */
export function declaredIn(sheet: string, media: string): Map<string, Map<string, string>> {
  const found = new Map<string, Map<string, string>>();
  const open: { head: string; from: number }[] = [];
  const text = withoutComments(sheet);
  let from = 0;
  for (const match of text.matchAll(/[{};]/g)) {
    if (match[0] === "{") open.push({ head: text.slice(from, match.index).trim(), from: match.index + 1 });
    else if (match[0] === "}") {
      const block = open.pop()!;
      if (open.some((outer) => outer.head === media) && !block.head.startsWith("@")) {
        const declarations = [...text.slice(block.from, match.index).matchAll(/([\w-]+)\s*:\s*([^;{}]+?)\s*(?=;|$)/g)];
        for (const selector of block.head.split(/,(?![^(]*\))/).map((one) => one.trim())) {
          const known = found.get(selector) ?? new Map<string, string>();
          for (const [, property, value] of declarations) known.set(property!, value!);
          found.set(selector, known);
        }
      }
    }
    from = match.index + 1;
  }
  return found;
}
