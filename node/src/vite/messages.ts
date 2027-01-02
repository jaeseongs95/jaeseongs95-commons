// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import type { Plugin } from "vite";

const PREFIX = "virtual:messages/";

/** The folder with the texts of the parts of this package; an application that uses them names it in `pageTexts`. */
export const PACKAGE_TEXTS: string = resolve(dirname(fileURLToPath(import.meta.url)), "../../messages");

export interface MessagesOptions {
  /** Folders with one `<language>.json` for each language; a relative one is taken from the root of Vite. */
  pageTexts: readonly string[];
  /** Java `.properties` bundles by their path without the suffix of the language and without `.properties`. */
  bundles: readonly string[];
  /** Each language with the suffix of its bundle files, as in `{ en: "", ko: "_ko" }`. */
  languages: Readonly<Record<string, string>>;
}

/**
 * Reads the text of a Java `.properties` file by the rules of `java.util.Properties.load(Reader)`: comment lines, logical lines
 * that go on after an odd number of backslashes, the separators `=`, `:` and white space, and the escapes.
 */
export function parseProperties(text: string): Record<string, string> {
  const lines = text.split(/\r\n|\r|\n/);
  const entries = new Map<string, string>();
  const unindented = (line: string) => line.replace(/^[ \t\f]+/, "");
  for (let next = 0; next < lines.length; ) {
    let line = unindented(lines[next++]!);
    // a comment never goes on, whatever it ends with
    if (line === "" || line.startsWith("#") || line.startsWith("!")) continue;
    while (endsInOddBackslashes(line)) {
      line = line.slice(0, -1);
      if (next < lines.length) line += unindented(lines[next++]!);
    }
    const key = /^(?:\\.|[^\\=: \t\f])*/s.exec(line)![0]!;
    const value = line.slice(key.length).replace(/^[ \t\f]*[=:]?[ \t\f]*/, "");
    entries.set(unescape(key), unescape(value));
  }
  return Object.fromEntries(entries);
}

function endsInOddBackslashes(line: string): boolean {
  let backslashes = 0;
  while (line.charAt(line.length - 1 - backslashes) === "\\") backslashes++;
  return backslashes % 2 === 1;
}

const ESCAPED: Readonly<Record<string, string>> = { t: "\t", n: "\n", r: "\r", f: "\f" };

function unescape(text: string): string {
  return text.replace(/\\(u[0-9a-fA-F]{4}|.)/gs, (_, escape: string) => {
    if (escape === "u") throw new Error(`malformed \\uxxxx escape in: ${text}`);
    return escape.length > 1 ? String.fromCharCode(parseInt(escape.slice(1), 16)) : (ESCAPED[escape] ?? escape);
  });
}

/** Every text of every language, from all sources. A key has one place, and every language has the same keys of the pages. */
function textsOf(root: string, { pageTexts, bundles, languages }: MessagesOptions): Map<string, Map<string, string>> {
  const read = (path: string) => readFileSync(resolve(root, path), "utf8");
  const names = Object.keys(languages);
  const all = new Map(names.map((language) => [language, new Map<string, string>()]));

  const add = (language: string, source: Record<string, string>) => {
    const texts = all.get(language)!;
    const twice = Object.keys(source).filter((key) => texts.has(key));
    if (twice.length > 0) throw new Error(`a text has one place, but these keys of ${language} stand in two sources: ${twice.join(", ")}`);
    for (const [key, value] of Object.entries(source)) texts.set(key, value);
  };

  for (const folder of pageTexts) {
    const pages = names.map((language) => ({ language, texts: JSON.parse(read(`${folder}/${language}.json`)) as Record<string, string> }));
    const keys = new Set(pages.flatMap(({ texts }) => Object.keys(texts)));
    for (const { language, texts } of pages) {
      const missing = [...keys].filter((key) => !Object.hasOwn(texts, key));
      if (missing.length > 0) throw new Error(`${folder}/${language}.json lacks keys that another language has: ${missing.join(", ")}`);
      add(language, texts);
    }
  }
  for (const bundle of bundles) {
    for (const [language, suffix] of Object.entries(languages)) add(language, parseProperties(read(`${bundle}${suffix}.properties`)));
  }
  return all;
}

/** `virtual:messages/<language>`: the texts of the pages and the message bundles of the server in one object. */
export function messages(options: MessagesOptions): Plugin {
  let root: string;
  return {
    name: "commons-web-messages",
    configResolved(config) {
      root = config.root;
    },
    resolveId: (id) => (id.startsWith(PREFIX) ? `\0${id}` : undefined),
    load(id) {
      if (!id.startsWith(`\0${PREFIX}`)) return undefined;
      const language = id.slice(PREFIX.length + 1);
      const texts = textsOf(root, options).get(language);
      if (!texts) throw new Error(`no such language of the messages: ${language}`);
      return `export default ${JSON.stringify(Object.fromEntries(texts))};`;
    },
  };
}
