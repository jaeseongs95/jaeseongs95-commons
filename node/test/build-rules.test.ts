// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the build and the lint of the package hold.
import { execFileSync } from "node:child_process";
import { copyFileSync, existsSync, mkdirSync, mkdtempSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { onDisk } from "../src/vite/on-disk.js";

veridgerKind("UNIT");

const root = resolve(import.meta.dirname, "..");
const otherCase = root.toUpperCase();
// only a file system that takes a path in another case can show it
const takesAnotherCase = otherCase !== root && existsSync(otherCase);

// TODO-CASE a path typed in another case comes back in the case of the disk, with the drive letter as it was given
test.runIf(takesAnotherCase)("a path typed in another case comes back in the case of the disk, with the drive letter as it was given", () => {
  const typed = join(otherCase, "SRC");

  const found = onDisk(typed);

  expect(found.slice(1)).toBe(realpathSync.native(join(root, "src")).slice(1));
  expect(found[0]).toBe(typed[0]);
});

/** What the lint says about one file at that place of a package with the rules of this one; an empty text when it passes. */
function lint(file: string, content: string): string {
  const folder = mkdtempSync(join(tmpdir(), "commons-web-lint-"));
  try {
    mkdirSync(join(folder, dirname(file)), { recursive: true });
    copyFileSync(join(root, ".oxlintrc.json"), join(folder, ".oxlintrc.json"));
    writeFileSync(join(folder, file), `${content}\n`);
    try {
      execFileSync(process.execPath, [join(root, "node_modules/oxlint/bin/oxlint"), "-c", ".oxlintrc.json", "--deny-warnings", "src"], {
        cwd: folder,
        encoding: "utf8",
        stdio: "pipe",
      });
      return "";
    } catch (failure) {
      return String((failure as { stdout: string }).stdout);
    }
  } finally {
    rmSync(folder, { recursive: true, force: true });
  }
}

// TODO-CASE the lint refuses what the browsers of the build targets do not have
test("the lint refuses what the browsers of the build targets do not have", () => {
  const uses = {
    "AbortSignal.any": "AbortSignal.any([]);",
    "URL.canParse": 'URL.canParse("/");',
    "Map.groupBy": "Map.groupBy([], String);",
    "Object.groupBy": "Object.groupBy([], String);",
    checkVisibility: "document.body.checkVisibility();",
    requestIdleCallback: "requestIdleCallback(() => {});",
  };

  for (const [name, use] of Object.entries(uses)) {
    expect(lint("src/probe.ts", use), name).toContain("no-restricted-");
  }
});

const importOf = (module: string) => `import * as part from "${module}";\nexport { part };`;

// TODO-CASE the lint refuses an import against the direction of the layers and takes one along it
test("the lint refuses an import against the direction of the layers and takes one along it", () => {
  const against: [string, string][] = [
    ["src/ui/probe.ts", "@inertiajs/react"],
    ["src/core/probe.ts", "@inertiajs/core"],
    ["src/core/probe.ts", "../ui/button.js"],
    ["src/ui/probe.ts", "../inertia/link.js"],
    ["src/ui/probe.ts", "../console/table.js"],
    ["src/inertia/probe.ts", "../console/table.js"],
    ["src/console/probe.ts", "../testing/page.js"],
  ];

  for (const [file, module] of against) {
    expect(lint(file, importOf(module)), `${file} imports ${module}`).toContain("no-restricted-imports");
  }
  expect(lint("src/ui/probe.ts", importOf("../core/format.js"))).toBe("");
  expect(lint("src/console/probe.ts", importOf("../inertia/link.js"))).toBe("");
});
