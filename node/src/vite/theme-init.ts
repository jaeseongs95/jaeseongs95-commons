// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import type { Plugin } from "vite";

const FILE = "theme-init.js";

export interface ThemeInitOptions {
  /** The key of `localStorage` under which the theme store of the application keeps the chosen theme. */
  storageKey: string;
}

/** The script that sets the theme of the document before the first paint. */
export function themeInitScript(storageKey: string): string {
  const template = readFileSync(resolve(dirname(fileURLToPath(import.meta.url)), "../../assets", FILE), "utf8");
  return template.replace("__STORAGE_KEY__", () => JSON.stringify(storageKey));
}

/**
 * Serves and builds `theme-init.js` at the base of the application. It is a file of its own, as a content security policy that
 * forbids inline scripts asks; the page loads it without `defer`, before the style sheets.
 */
export function themeInit({ storageKey }: ThemeInitOptions): Plugin {
  const source = themeInitScript(storageKey);
  let base: string;
  return {
    name: "commons-web-theme-init",
    configResolved(config) {
      base = config.base;
    },
    configureServer(server) {
      // before the middlewares of Vite, so the address still has the base
      server.middlewares.use((request, response, next) => {
        if (request.url?.split("?")[0] !== `${base}${FILE}`) {
          next();
          return;
        }
        response.setHeader("Content-Type", "text/javascript; charset=utf-8");
        response.setHeader("Cache-Control", "no-cache");
        response.end(source);
      });
    },
    generateBundle() {
      this.emitFile({ type: "asset", fileName: FILE, source });
    },
  };
}
