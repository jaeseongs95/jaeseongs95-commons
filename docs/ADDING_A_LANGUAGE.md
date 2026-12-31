# Adding a Language

**English** | [한국어](ADDING_A_LANGUAGE.ko.md) · [Documentation](README.md)

This guide shows how to add a new independent language root (such as `node/` for TypeScript or `python/` for Python) to `jaeseongs95-commons` without coupling its build, dependencies, or releases to `java/`.

## Prerequisites

- Decide the top-level directory name (lowercase ecosystem name: `node`, `python`, `go`, `rust`, etc.).
- Confirm the shared rules in [`AGENTS.md`](../AGENTS.md): product-agnostic APIs, OS-neutral behavior, Apache-2.0 compatible dependencies, and public-text hygiene.
- Verify the target package registry on GitHub Packages (or the ecosystem's official registry configured for this repository).

## Steps

1. **Create an independent language directory at the repository root.**
   Place the language's own toolchain pin, manifest, lockfile, build scripts, source packages, tests, and end-to-end consumer tests strictly inside `<lang>/`. Do not place language-specific manifests or lockfiles at the repository root.

   ```text
   <lang>/
     README.md / README.ko.md
     <toolchain-and-lockfiles>
     <packages-or-modules>
   ```

2. **Follow the shared contracts.**
   - Keep modules single-purpose, one-way dependent, and free of consuming-product names or hardcoded policy values.
   - Use standard library APIs and capability detection instead of OS-name branching.
   - Keep SQL ANSI-portable and match the minimum supported DBMS versions listed in the root [`README.md`](../README.md).
   - Add SPDX license headers (`SPDX-License-Identifier: Apache-2.0`, `Copyright (C) 2026 Jaeseong Song`) to every source file.

3. **Connect shared test databases via `../dev/test-db/`.**
   Reuse [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml) rather than creating duplicate database services. Resolve password files relative to `<lang>/` as `../dev/test-db/<file>.pw` (and start containers from the repository root with `docker compose -f dev/test-db/compose.yaml`).

4. **Add an independent GitHub Actions publish workflow.**
   Create `.github/workflows/publish-<lang>.yml` following the repository's least-privilege workflow hardening rules:
   - Top-level `permissions: {}`; grant `contents: read` / `packages: read` to the build job and `packages: write` only to the separate publish job.
   - Pin every external action to a full 40-character commit SHA and set `persist-credentials: false` on checkouts.
   - Pass untrusted event values through `env:` variables (never inline `${{ ... }}` in `run:`).
   - Run commands with `working-directory: <lang>`.
   - Gate the workflow on a language-prefixed SemVer tag: `<lang>-vX.Y.Z` (for example `node-v0.1.0`, `python-v0.1.0`), reserving bare `vX.Y.Z` for the existing `java/` line (`publish-java.yml`).
   - Verify the tag points to a commit on `main` and matches the version manifest inside `<lang>/`.
   - Separate build/test/checksum staging from artifact publishing.

5. **Document the language root.**
   - Add `<lang>/README.md` and `<lang>/README.ko.md` with prerequisites, build/test commands, package coordinates, and a quick start.
   - Add the language row to the Languages table in the root [`README.md`](../README.md) and [`README.ko.md`](../README.ko.md).
   - Add links in [`docs/README.md`](README.md) and [`docs/README.ko.md`](README.ko.md), and document test commands in [`docs/TESTING.md`](TESTING.md) / [`docs/TESTING.ko.md`](TESTING.ko.md).
   - Update [`AGENTS.md`](../AGENTS.md) if the language introduces new repository-wide conventions.

## Verification

- Clean build, unit tests, lint/type checks, and integration tests pass from inside `<lang>/` without invoking any other language root's build tool.
- Triggering a dry run or staging job for `<lang>` verifies that artifacts carry the exact package coordinates and SHA-256 manifest.
- A release tagged for another language (for example `vX.Y.Z` or another `<other>-vX.Y.Z`) does not trigger or fail `publish-<lang>.yml`.
- All relative links in new and updated English/Korean docs resolve cleanly.
