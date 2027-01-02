# jaeseongs95-commons (TypeScript)

**English** | [한국어](README.ko.md) · [Repository Root](../README.md)

Independent npm root of `jaeseongs95-commons`: one package, `@jaeseongs95/commons-web`, with screen parts for React 19 and Inertia 3 applications (Base UI, Tailwind CSS 4). It is ESM with type declarations and knows nothing about the applications that use it. The license is Apache-2.0.

## Prerequisites

- Node.js 24 or later
- A GitHub token with `read:packages`: the package and the test-only `@jaeseongs95/veridger-test-adapter` dependency come from GitHub Packages, which asks for a login even for public packages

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

```css
@import "@jaeseongs95/commons-web/styles/theme.css";
@import "@jaeseongs95/commons-web/styles/base.css";
@import "@jaeseongs95/commons-web/styles/console.css";
```

`theme.css` imports Tailwind CSS and sets the system font; an application that has its own sets `--font-sans` after it.

## Building and testing

Run inside `node/`:

```sh
npm install
npm run build      # dist/: the entries and what they import
npm run typecheck  # every source and test
npm run lint       # accessibility, browser support and the direction of the layers
npm test           # Vitest in a random order; COMMONS_TEST_SEED=<seed> runs an order again
```

The lint lets the layers import in one direction only: `.` <- `ui` <- `inertia` <- `console`.
