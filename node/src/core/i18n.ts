// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts of the pages. The bundles are the ones of the application: its own texts with those of this package (messages/*.json).
import { numberFormat } from "./intl.js";

/** What loads the texts of each language, by the name of the language. */
export type Bundles = Record<string, () => Promise<Record<string, string>>>;

let bundle: Record<string, string> = {};
let language = "en";

/**
 * Loads the texts of a language; the page starts after it. A locale without a bundle takes the one of `fallback`, and a
 * `fallback` without a bundle is refused. The texts and the language change together, once they are loaded.
 */
export async function loadTexts(locale: string, bundles: Bundles, fallback: string): Promise<void> {
  const chosen = Object.hasOwn(bundles, locale) ? locale : fallback;
  const load = Object.hasOwn(bundles, chosen) ? bundles[chosen] : undefined;
  if (!load) throw new Error(`there is no bundle of texts for the language "${chosen}"`);
  const texts = await load();
  language = chosen;
  bundle = texts;
}

/** The language of the loaded texts. */
export const locale = (): string => language;

/** True when there is a text for the key. */
export const hasText = (key: string): boolean => Object.hasOwn(bundle, key);

/** The text of a choice: `limit#text` from the limit on, `limit<text` above it; below the first limit the first text. */
function chosen(value: number, choices: string): string {
  let text = "";
  for (const [index, choice] of choices.split("|").entries()) {
    const [, limit, sign, words] = /^([^#<]*)([#<])(.*)$/.exec(choice) ?? ["", "0", "#", choice];
    if (index === 0 || (sign === "<" ? value > Number(limit) : value >= Number(limit))) text = words ?? "";
  }
  return text;
}

/**
 * The text of a key with its arguments, by the rules of java.text.MessageFormat that the bundles use: a doubled quote is a quote,
 * {0} is a value with the digits grouped, {0,number,#} is a value without grouping, and {0,choice,0#none|1#one|1<{0} many} is the
 * text of the last limit that the value reaches. A text without arguments is taken as it
 * stands, as the server does.
 */
export function t(key: string, ...args: unknown[]): string {
  const text = hasText(key) ? bundle[key]! : key;
  if (args.length === 0) return text;
  return text
    .replace(/''/g, "\u0000")
    .replace(/'([^']*)'/g, "$1")
    .replace(/\{(\d+),choice,((?:[^{}]|\{\d+})*)}/g, (_, index: string, choices: string) => chosen(Number(args[Number(index)]), choices))
    .replace(/\{(\d+)(,number,#)?}/g, (_, index: string, plain: string | undefined) => {
      const value = args[Number(index)];
      if (typeof value === "number") return plain ? String(value) : numberFormat(language).format(value);
      return value === null || value === undefined ? "" : String(value);
    })
    .replaceAll("\u0000", "'");
}
