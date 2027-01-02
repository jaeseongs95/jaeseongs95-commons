// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// An application that has only what `npm pack` makes of this package: it installs the archive, builds with its plugins and styles,
// and holds every entry of the screen parts.
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterAll, beforeAll, expect, test } from "vitest";

veridgerKind("E2E");

const root = resolve(import.meta.dirname, "..");
const PACKAGE = "@jaeseongs95/commons-web";
/** The libraries of which a document never holds two copies. */
const SINGLE = ["react", "react-dom", "@inertiajs/react", "@inertiajs/core"];
/** Peers that only the tests of an application use. */
const FOR_TESTS = ["@testing-library/react", "@testing-library/user-event", "vitest"];

interface Manifest {
  name: string;
  dependencies?: Record<string, string>;
  devDependencies: Record<string, string>;
  peerDependencies: Record<string, string>;
}

const json = <T>(path: string) => JSON.parse(readFileSync(path, "utf8")) as T;

let consumer: string;
let installed: string;

/** npm runs this test; what it tells its scripts about this package must not reach the installation of the application. */
function npm(folder: string, ...args: string[]): string {
  const cli = process.env.npm_execpath;
  if (!cli) throw new Error("run this test with npm run e2e");
  const env = Object.fromEntries(Object.entries(process.env).filter(([name]) => !name.startsWith("npm_")));
  return execFileSync(process.execPath, [cli, ...args], { cwd: folder, env, encoding: "utf8", stdio: "pipe" });
}

beforeAll(() => {
  consumer = mkdtempSync(join(tmpdir(), "commons-web-consumer-"));
  cpSync(join(root, "e2e/consumer"), consumer, { recursive: true });
  const [packed] = JSON.parse(npm(root, "pack", "--json", "--pack-destination", consumer)) as { filename: string }[];

  // the versions that the package is built with, each from one place
  const own = json<Manifest>(join(root, "package.json"));
  const versionOf = (name: string) => own.devDependencies[name]!;
  const peers = Object.keys(own.peerDependencies).filter((name) => !FOR_TESTS.includes(name));
  writeFileSync(
    join(consumer, "package.json"),
    JSON.stringify({
      name: "consumer",
      private: true,
      type: "module",
      dependencies: {
        [PACKAGE]: `file:./${packed!.filename}`,
        ...Object.fromEntries(peers.map((name) => [name, versionOf(name)])),
        "@tailwindcss/vite": versionOf("tailwindcss"),
        "@vitejs/plugin-react": versionOf("@vitejs/plugin-react"),
      },
    }),
  );
  npm(consumer, "install", "--ignore-scripts", "--no-audit", "--no-fund");
  execFileSync(process.execPath, [join(consumer, "node_modules/vite/bin/vite.js"), "build"], {
    cwd: consumer,
    env: { ...process.env, NODE_ENV: "production" },
    stdio: "pipe",
  });
  installed = join(consumer, "node_modules", PACKAGE);
});

afterAll(() => rmSync(consumer, { recursive: true, force: true }));

/** Every file below a folder, without the folders of installed packages. */
function filesOf(folder: string): string[] {
  return readdirSync(folder, { withFileTypes: true }).flatMap((entry) => {
    const path = join(folder, entry.name);
    if (!entry.isDirectory()) return [path];
    return entry.name === "node_modules" ? [] : filesOf(path);
  });
}

const builtFiles = (extension: string) => filesOf(join(consumer, "dist")).filter((file) => file.endsWith(extension));
const scripts = () => filesOf(join(installed, "dist")).filter((file) => file.endsWith(".js"));

// TODO-CASE the style sheet of an application has the classes that only the installed package names
test("the style sheet of an application has the classes that only the installed package names", () => {
  const css = builtFiles(".css").map((file) => readFileSync(file, "utf8")).join("");
  // utilities with a value in brackets: no style sheet of the package and no file of the application writes one
  const named = scripts().flatMap((file) => readFileSync(file, "utf8").match(/(?<![\w-])[a-z][a-z-]*-\[[^\]\s"'`]+\]/g) ?? []);

  expect(named.length).toBeGreaterThan(0);
  expect(named.filter((name) => css.includes(name.replace(/[^\w-]/g, "\\$&")))).not.toEqual([]);
});

// TODO-CASE an application holds one copy of React and of Inertia, which the package takes as peers
test("an application holds one copy of React and of Inertia, which the package takes as peers", () => {
  const found = new Map<string, number>();
  const visit = (modules: string) => {
    if (!existsSync(modules)) return;
    for (const entry of readdirSync(modules)) {
      const folders = entry.startsWith("@") ? readdirSync(join(modules, entry)).map((name) => join(modules, entry, name)) : [join(modules, entry)];
      for (const folder of folders) {
        if (!existsSync(join(folder, "package.json"))) continue;
        const { name } = json<Manifest>(join(folder, "package.json"));
        found.set(name, (found.get(name) ?? 0) + 1);
        visit(join(folder, "node_modules"));
      }
    }
  };

  visit(join(consumer, "node_modules"));

  for (const name of SINGLE) expect(found.get(name), name).toBe(1);
  const manifest = json<Manifest>(join(installed, "package.json"));
  expect(manifest.dependencies ?? {}).toEqual({});
  expect(Object.keys(manifest.peerDependencies)).toEqual(expect.arrayContaining(SINGLE));
});

// TODO-CASE nothing that is published names a product that uses the package
test("nothing that is published names a product that uses the package", () => {
  const product = /veridger|ledger|장부/i;
  const named = filesOf(installed).filter((file) => {
    if (file !== join(installed, "package.json")) return product.test(file.slice(installed.length)) || product.test(readFileSync(file, "utf8"));
    // what only the development of the package installs is no part of what an application gets
    return product.test(JSON.stringify({ ...json<Manifest>(file), devDependencies: {} }));
  });

  expect(named).toEqual([]);
});

// TODO-CASE every text that a published part asks for is in the published texts, and none of them is a word of a product
test("every text that a published part asks for is in the published texts, and none of them is a word of a product", () => {
  const texts = json<Record<string, string>>(join(installed, "messages/en.json"));
  const asked = scripts().flatMap((file) =>
    Array.from(readFileSync(file, "utf8").matchAll(/\b(?:t|hasText)\(\s*"([\w.]+)"\s*[,)]/g), (match) => match[1]!),
  );

  expect(asked.filter((key) => !Object.hasOwn(texts, key))).toEqual([]);
  expect(Object.keys(texts).filter((key) => /^(?:grants|rules|reviewGuidelines)\./.test(key))).toEqual([]);
});

// TODO-CASE the plugins of the installed package give an application its texts, its first theme and compressed files
test("the plugins of the installed package give an application its texts, its first theme and compressed files", () => {
  const code = builtFiles(".js").map((file) => readFileSync(file, "utf8")).join("");

  // one text of the application and one of the package, in both languages
  const packaged = json<Record<string, string>>(join(installed, "messages/ko.json"));
  expect(code).toContain("A title of the application");
  expect(code).toContain("애플리케이션의 제목");
  expect(code).toContain(Object.keys(packaged)[0]);
  expect(readFileSync(join(consumer, "dist/theme-init.js"), "utf8")).toContain('"consumer.theme"');
  expect(builtFiles(".css.br")).not.toEqual([]);
});
