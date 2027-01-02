// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The compressed forms that the build writes beside its files.
import { createHash } from "node:crypto";
import { mkdirSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { brotliDecompressSync, gunzipSync } from "node:zlib";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { compressed, precompress } from "../src/vite/precompress.js";

veridgerKind("UNIT");

// TODO-CASE each compressed form of a file gives back its bytes, and the same bytes give the same forms
test("each compressed form of a file gives back its bytes, and the same bytes give the same forms", () => {
  const bytes = Buffer.from("export const word = \"낱말\";\n".repeat(200));

  const forms = compressed(bytes);

  expect(brotliDecompressSync(forms[".br"])).toEqual(bytes);
  expect(gunzipSync(forms[".gz"])).toEqual(bytes);
  expect(compressed(bytes)).toEqual(forms);
  // the byte of the gzip header that names the system it was made on: "unknown", so that every system writes the same file
  expect(forms[".gz"][9]).toBe(255);
});

// TODO-CASE the build writes a compressed form only where it is smaller than the file
test("the build writes a compressed form only where it is smaller than the file", () => {
  const folder = mkdtempSync(join(tmpdir(), "commons-web-precompress-"));
  try {
    mkdirSync(join(folder, "assets"));
    writeFileSync(join(folder, "assets", "words.js"), "export const word = 1;\n".repeat(200));
    // digests of a counter: no compression makes them smaller, and every run has the same ones
    const noise = Array.from({ length: 64 }, (_, block) => createHash("sha256").update(String(block)).digest());
    writeFileSync(join(folder, "assets", "noise.js"), Buffer.concat(noise));
    const written = precompress({ files: /^assets\/.+\.js$/, smallestBytes: 1024 }).writeBundle as unknown as (options: { dir: string }, bundle: object) => void;

    written({ dir: folder }, { "assets/words.js": {}, "assets/noise.js": {} });

    expect(readdirSync(join(folder, "assets")).sort()).toEqual(["noise.js", "words.js", "words.js.br", "words.js.gz"]);
  } finally {
    rmSync(folder, { recursive: true, force: true });
  }
});

// TODO-CASE the build compresses only the named files of at least the given size, also with an expression that has the global flag
test("the build compresses only the named files of at least the given size, also with an expression that has the global flag", () => {
  const folder = mkdtempSync(join(tmpdir(), "commons-web-precompress-"));
  try {
    mkdirSync(join(folder, "assets"));
    const text = "word ".repeat(200);
    writeFileSync(join(folder, "assets", "a.css"), text);
    writeFileSync(join(folder, "assets", "b.css"), text);
    writeFileSync(join(folder, "assets", "c.js"), text);
    writeFileSync(join(folder, "assets", "small.css"), text.slice(1));
    const written = precompress({ files: /\.css$/g, smallestBytes: text.length }).writeBundle as unknown as (
      options: { dir: string },
      bundle: object,
    ) => void;

    written({ dir: folder }, { "assets/a.css": {}, "assets/b.css": {}, "assets/c.js": {}, "assets/small.css": {} });

    expect(readdirSync(join(folder, "assets")).sort()).toEqual(
      ["a.css", "a.css.br", "a.css.gz", "b.css", "b.css.br", "b.css.gz", "c.js", "small.css"],
    );
  } finally {
    rmSync(folder, { recursive: true, force: true });
  }
});
