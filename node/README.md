# jaeseongs95-commons (TypeScript)

**English** | [한국어](README.ko.md) · [Repository Root](../README.md)

Independent npm root of `jaeseongs95-commons`: one package, `@jaeseongs95/commons-web`, with screen parts for React 19 and Inertia 3 applications (Base UI, Tailwind CSS 4). It is ESM with type declarations and knows nothing about the applications that use it. The license is Apache-2.0.

## Prerequisites

- Node.js 24 or later
- A GitHub token with `read:packages`: the package and the dependency that reports its test results come from GitHub Packages, which asks for a login even for public packages

Keep the token in your user configuration (`~/.npmrc`), never in a file of a repository:

```ini
//npm.pkg.github.com/:_authToken=<token>
```

## Using the package

Point the scope at GitHub Packages in the `.npmrc` of your project, then install an exact version:

```ini
@jaeseongs95:registry=https://npm.pkg.github.com
```

```sh
npm install --save-exact @jaeseongs95/commons-web
```

React, Inertia, Base UI, Tailwind CSS and the other libraries that the parts use are peer dependencies: the application installs them, so a document never runs two copies of them.

| Entry | What it holds |
|---|---|
| `.` | Functions without screen parts: texts, input composition, formats, addresses, theme, columns, rows, network, device, page state, kept pages, passkeys |
| `./ui` | Screen parts that do not know Inertia |
| `./inertia` | Kept pages, visits, requests, forms, confirmations, links |
| `./console` | Lists, filters, tables, search, the frame of the screens |
| `./console/phone`, `./console/tablet`, `./console/desktop` | The frame of one kind of device, so that a page gets the code of its device only |
| `./vite` | Build plugins |
| `./testing` | Tools for the tests of an application |
| `./styles/theme.css`, `./styles/base.css`, `./styles/console.css` | Color tokens, base rules, rules of the devices |
| `./messages/en.json`, `./messages/ko.json` | The texts of the parts |

The libraries of `./testing` and `./vite` are optional peer dependencies, which an application installs when it uses the entry: `vite` for `./vite`; `vitest`, `@testing-library/react` and `@testing-library/user-event` for `./testing`. The ranges are in `peerDependencies` of the package.

### Tests of an application

jsdom lacks parts of a browser that the screen parts use. A setup file of Vitest fills them and cleans up after each test:

```ts
// test/setup.ts
import { prepareDom } from "@jaeseongs95/commons-web/testing";

prepareDom();
```

```ts
// vitest.config.ts
export default defineConfig({ test: { environment: "jsdom", setupFiles: ["test/setup.ts"] } });
```

```css
@import "@jaeseongs95/commons-web/styles/theme.css";
@import "@jaeseongs95/commons-web/styles/base.css";
@import "@jaeseongs95/commons-web/styles/console.css";
```

`theme.css` imports Tailwind CSS and sets the system font; an application that has its own sets `--font-sans` after it.

## Build plugins

`./vite` takes every value of the application as an argument:

```ts
import { messages, onDisk, PACKAGE_TEXTS, precompress, themeInit } from "@jaeseongs95/commons-web/vite";

export default defineConfig({
  plugins: [
    // virtual:messages/<language>: the texts of the parts, of the pages and of the Java bundles of the server
    messages({ pageTexts: [PACKAGE_TEXTS, "src/messages"], bundles: ["../resources/messages/errors"], languages: { en: "", ko: "_ko" } }),
    // theme-init.js at the base; storageKey is the key of the theme store
    themeInit({ storageKey: "app.theme" }),
    // .br and .gz beside the chosen files of the build
    precompress({ files: /^assets\/.+\.(?:js|css|svg)$/, smallestBytes: 1024 }),
  ],
  resolve: { alias: { "@": onDisk(fileURLToPath(new URL("./src", import.meta.url))) } },
});
```

A page loads the theme script before its style sheets, as a file of its own: `<script src="<base>theme-init.js"></script>`. A key of a text has one place, every language has the same page texts, and a `.properties` file is read as `java.util.Properties` reads it.

## Building and testing

Run inside `node/`:

```sh
npm install
npm run build      # dist/: the entries and what they import
npm run typecheck  # every source and test
npm run lint       # accessibility, browser support and the direction of the layers
npm test           # Vitest in a random order; COMMONS_TEST_SEED=<seed> runs an order again
npm run e2e        # builds, packs, installs the archive into an application (e2e/consumer) and builds that; needs a public npm registry
```

The lint lets the layers import in one direction only: `.` <- `ui` <- `inertia` <- `console`.
