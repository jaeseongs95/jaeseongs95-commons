# Changelog

All notable changes to this repository are documented here. The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning 2.0.0](https://semver.org/).

[한국어](CHANGELOG.ko.md)

## [Unreleased]

## [0.1.2] - 2026-12-29

### Security

- `commons-process`: `ToolProcess.Request.toString()` now redacts environment variable values (`<hidden>` / `<unset>`) and omits variable values from rejected environment errors. Command arguments remain visible in process lists and `toString()`, as documented on `Request`.
- `commons-server`: `ReleaseJarSignature.verify(...)` now opens the JAR once in verification mode and reads `Implementation-Version` from the verified manifest reference.
- `commons-server`: `BodyGuardFilter` now inspects request bodies whose length is undeclared (including requests with neither `Content-Length` nor `Transfer-Encoding`) up to the configured limit plus one byte before forwarding a buffered request wrapper.

### Fixed

- `commons-server`: `BodyGuardFilter` validates `maxBodyBytes` at construction time (`0` to `Integer.MAX_VALUE - 9`) and throws `IllegalArgumentException` for out-of-range limits.
- `commons-base`: `SecretValue.destroy()`, `reveal()`, `revealBytes()`, and `equals(...)` now coordinate access so concurrent reads either return the complete secret or throw `IllegalStateException`.
- `commons-files`: `OwnerOnly.kindOf(...)`, `OwnerOnly.ownerOfNewFiles(...)`, and `KernelPaths.physical(...)` now resolve relative paths against the current working directory before walking ancestors.
- `commons-test`: `TestDatabase.createNamedDatabase(...)` preserves JDBC query parameters (such as TLS options) when connecting to a MariaDB or MySQL server to create the schema.
- `commons-gradle`: `BuildLogicCoverageCheck` evaluates Sonar inclusion patterns against both module and fallback project base directories, matching exclusion behavior, and aligns `@Nullable` annotations under `@NullMarked`.
- `commons-process`: `ToolProcess.Request` and `ToolProcess.startStdio(...)` annotate environment maps as `Map<String, @Nullable String>` under `@NullMarked` to match the contract that `null` values unset variables.

## [0.1.1] - 2026-12-29

### Fixed

- The Gradle wrapper script is committed as executable, so the release workflow can build on Linux. The release of 0.1.0 stopped before anything was uploaded; 0.1.1 is the first version in GitHub Packages and has the same code as 0.1.0.

## [0.1.0] - 2026-12-29

### Added

- Eleven modules, released together under one version: `commons-base`, `commons-files`, `commons-crypto`, `commons-process`, `commons-json`, `commons-database`, `commons-migration`, `commons-spring`, `commons-server`, `commons-test` and `commons-gradle`. They are Java 25 libraries on Spring Boot 4.1 and behave the same on Windows, Linux and macOS.
- `commons-database`: SQL dialects of PostgreSQL, Oracle, MySQL, MariaDB, SQL Server, Db2 and H2 for column types, DDL, row limits, row locks and upserts, with connection setup, transactions, error translation and encrypted columns. Long texts on Oracle are bound whole, so no character is split.
- `commons-migration`: history-based migration that translates each script to the connected product, applies it once even when two runners start together, and resumes a script on products whose DDL commits at once.
- `commons-test`: test support for child JVMs, file system features, links, Git repositories, TLS stand-ins and real test databases, including lock-wait observation on all six products.
- `commons-gradle`: a convention plugin with coverage (including plugin code run in TestKit builds), test suites, a `databaseTest` task for six test database servers, a machine-wide heap ledger, mutation testing, compiler warning and managed version checks, and jar signing.
- `dev/test-db`: a Docker Compose file with pinned images of the six test database servers, bound to the loopback address.
- Repository rules: GitFlow branching, signed commits, Apache-2.0 license and the release procedure in `docs/RELEASING.md`.

[0.1.2]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.2
[0.1.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.1
[0.1.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.0
