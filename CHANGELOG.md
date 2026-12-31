# Changelog

All notable changes to this repository are documented here. The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning 2.0.0](https://semver.org/).

**English** | [한국어](CHANGELOG.ko.md)

## [Unreleased]

## [0.5.2] - 2026-12-31

### Fixed

- `build-logic`: Isolated `VeridgerTestRepositoryPluginTest` TestKit runs from host `GITHUB_ACTOR`, `GITHUB_TOKEN`, `GRADLE_USER_HOME`, and `ORG_GRADLE_PROJECT_*` environment variables and added an explicit credential-environment check for `PREFER_PROJECT` mode. (`v0.5.1` stopped before publishing to GitHub Packages because that test inherited CI environment variables; `v0.5.2` supersedes it.)

## [0.5.1] - 2026-12-31

### Fixed

- `commons-files`: Replaced `PortableGlob.below(String)` prefix group expansion with a linear-time, linear-space forward DAG NFA validator and single-pass empty-alternative scanner, blocking dot-only character-class segments and empty group alternatives without exponential memory growth.
- `commons-files`: Replaced the partial `PortableGlob` case-folding alias list with a lazy Union-Find equivalence table covering all Unicode simple case-folding relationships so character ranges preserve monotonicity across every equivalence class.
- `commons-files`: Preserved draft cleanup failures as suppressed exceptions when `AtomicFiles.replaceWithProperties` throws a `RuntimeException` or `Error`, and ensured `OwnerOnlyCheckTest` cleans up any temporary build directory it creates across drives.
- `commons-process`: Filtered `null` keys consistently in `EnvironmentNames.ignoresCase`.
- `commons-base`: Removed a redundant null check in `FrozenValues`.
- `commons-database`: Expanded `ClosedSqlParser` disallowed unquoted identifiers to cover the union of strict reserved keywords across PostgreSQL 18, Oracle 23ai, MySQL 8.4, MariaDB 11.8, SQL Server 2022, and H2 2.4.240 while keeping practical non-reserved column/table names allowed; made implicit `first`/`last` table aliases symmetric with explicit `AS` aliases; validated `delegate` before validating overrides and cached parsed parameter templates in `ConfiguredColumnTypes`.
- `commons-migration`: Unified `SchemaMetadata` identifier normalization and preserved static-analysis untainted flow without weakening identifier validation.
- `commons-server`: Made `BodyGuardFilter.BufferedBodyRequest.setCharacterEncoding` a no-op after `getReader()` per Jakarta Servlet 6.1, and isolated all JAR-signature test methods with per-method `@TempDir` folders.
- `commons-spring`: Completed test coverage for the default `"transactionManager"` fallback and `@Primary` selection in `GuardedWriteAdmissionTest`, removed duplicate stereotype annotation on a test helper, and asserted the root `IllegalArgumentException` in negative YAML length binding tests.
- `build-logic` / CI / E2E: Migrated `VeridgerSettingsPlugin` and `VeridgerTestRepositoryPlugin` from cross-project extra properties to a Gradle 9 Isolated Projects-compatible `BuildService` honoring `FAIL_ON_PROJECT_REPOS`, `PREFER_SETTINGS`, and `PREFER_PROJECT`; checked null repository URLs before name checks; added `build-logic` unit/TestKit tests wired into root `check`; extended `commons-e2e` with `GuardedWriteProperties`/`GuardedWriteAdmission` verification; tightened `.github/workflows/publish-java.yml` release-tag gating to `v0`–`v9` prefixes; removed a duplicate `.gitignore` line.

## [0.5.0] - 2026-12-31

### Added

- Added `java/README.md` and `java/README.ko.md` as the Java language-root quick start guides.
- Added `docs/ADDING_A_LANGUAGE.md` and `docs/ADDING_A_LANGUAGE.ko.md` describing how to add independent language roots (`node/`, `python/`, etc.) alongside `java/` using shared `dev/test-db/` and per-language `<lang>-vX.Y.Z` release workflows.

### Changed

- Reorganized the repository into independent language roots: moved the Gradle wrapper, build configuration, `build-logic/`, `commons-e2e/`, and all eleven Java modules under `java/`. Shared documentation, license, repository rules, and `dev/test-db/` remain at the repository root. **Maven coordinates (`io.github.jaeseongs95.commons:commons-<area>:<version>`) and Java package names are unchanged.**
- Split the release workflow into `.github/workflows/publish-java.yml`, running builds inside `java/` and gating execution on Java release tags (`vX.Y.Z`, excluding language-prefixed `*-vX.Y.Z` tags) so future language releases do not trigger Java publishing.
- Updated `CommonsLibraryPlugin` to locate the shared test database password files at `../dev/test-db` relative to `java/`, consolidated test repository resolution into `build-logic` (`VeridgerSettingsPlugin` and `VeridgerTestRepositoryPlugin`) supporting settings-level `dependencyResolutionManagement` repositories with null-safe URL checks, updated `.gitignore` and `.gitattributes` (`*.pw`, `*.sh` LF), and refreshed `AGENTS.md`, `README*`, `CONTRIBUTING*`, `SECURITY*`, and `docs/*` (including IDE `java/` root guidance).
- Hardened `PortableGlob` with a code-point Thompson NFA (fixing supplementary-character matching, empty character class rejection, symmetric Unicode simple case folding, NUL class endpoints, and strict `below(...)` segment validation), `PathText` end-of-string anchors and `overlaps` checks, `OwnerOnly` probe cleanup exception preservation and normalized parent lookup, `AtomicFiles`/`LocalFileSealer` single-source target path validation, `FrozenValues` single-step transform semantics, `EnvironmentNames` null-key safety, `ClosedSqlParser` reserved-keyword union coverage, `ConfiguredColumnTypes` pre-rendered fixed type caching, `SchemaMetadata` empty bit-literal rejection, `BodyGuardFilter` Servlet 6.1 stream/reader mutual exclusion and checked encoding errors, `GuardedWriteAdmission` ancestor transaction manager counting and bean type checks, and `GuardedWriteProperties` explicit `@ConstructorBinding` for Spring Boot 4 property binding.
- Enforced strict test idempotency and concurrency isolation across Java test suites (unique per-test H2 databases and pools, isolated TestKit and Spring test contexts, `@ResourceLock(Resources.TIME_ZONE)`, guaranteed `Thread.interrupted()` cleanup in `finally`, per-method `@TempDir` isolation, scoped child-process assertions, and generous `assertTimeoutPreemptively` bounds).

## [0.4.0] - 2026-12-31

### Added

- `commons-database`: Expanded `ColumnTypes` to thirteen standard portable SQL types (`smallintType`, `integerType`, `bigintType`, `decimalType(precision, scale)`, `booleanType`, `charType(length)`, `varcharType(length)`, `nvarcharType(length)`, `clobType`, `dateType`, `timestampType`, `varbinaryType(length)`, `blobType`, plus `booleanLiteral` and `identityClause`) with physical-limit Javadoc across all seven engines (`TIME` is excluded because Oracle 12.2+ has no native SQL `TIME` type).
- `commons-database`: Added `ColumnTypeTemplates` (positive grammar allowlist with no-echo validation), `ColumnTypeOverrides`, `ConfiguredColumnTypes`, `ConfiguredSqlTarget`, and `SqlTarget.overrideKey()`.
- `commons-database`: Added ANSI `DATE 'YYYY-MM-DD'` literal support (`SqlDialect.validateIsoDate`, `dateLiteral`) and `CAST` support for `SMALLINT`, `INTEGER`, `DECIMAL(p, s)`, and `DATE` (`castSmallintType`, `castIntegerType`, `castDecimalType`, `emitCastToDate`) in `CommonSql`.
- `commons-database`: Added `DatabaseTransactionSupport` static factories for wiring single or multiple `DataSource` instances, and `DataSourceFactory.PoolOptions`.
- `commons-database`: Added `JsonRecords.withEnum`, `withLong`, and `withBoolean`, plus `SqlStatement(SqlTarget)` and `ConnectedDialect(DataSource, ColumnTypeOverrides)`.
- `commons-migration`: Added `MigrationScript.of(long, String, String)`, `SqlTarget` overloads on `HistoryMigrator`, and promoted `ScriptTranslator` to a public API accepting `SqlTarget` or `(ColumnTypes, DdlSyntax)`.
- `commons-spring`: Added `CommonsDatabaseTypeProperties` and `CommonsDatabaseTypesAutoConfiguration` (`commons.database.types.*` YAML column type overrides).
- `commons-base`, `commons-json`, `commons-files`, `commons-crypto`, `commons-process`, `commons-server`, `commons-gradle`: Added `BoundedText` and `TextDigests` in `commons-base`, `SecretValue.isEmpty()`, `PrettyJson` custom `JsonMapper` overload, `CanonicalJson.digestHex`/`hmacSha256`, `OwnerOnly` explicit `UserPrincipal` overloads, `LocalPrivateStorage.strict`, `ProcessWatch` `startTolerance` overload, `Challenges(Clock, Duration, SecureRandom)`, `AccessTokens` clock-skew/authorities overloads, `BodyGuardFilter` `MediaType` overloads, `CatalogMessageSource` BCP 47 / `defaultLocale` support, and configurable Java version / version-catalog name on `JavaConventionsPlugin`.

### Changed

- `commons-database`: `DatabaseTransactionConfiguration` now uses generic bean names (`transactionManager`, `databaseJdbcClient`, `databaseErrorTranslationAdvisor`, `databaseTransactionBinding`), removes `@Qualifier("store")`, accepts an optional `AdvisedPackages` bean (defaulting to `AdvisedPackages.EMPTY`), and no longer forces `proxyTargetClass = true`.
- `commons-database`: `EmptyTextAsNullDataSource` streams large `Clob` writes in surrogate-safe chunks and frees temporary CLOBs; `DataSourceFactory` no longer mutates global `System.setProperty`.
- `commons-migration`: `ScriptTranslator` rejects unrecognized `${...}` placeholders inside SQL code spans (fail closed), performs case-insensitive placeholder and DDL clause matching, performs single-pass uppercase ANSI type substitution, and preserves `ON DELETE CASCADE`; `SchemaMetadata` reads integer `1`/`0` from `DdlSyntax.sessionBackslashEscapesQuery()`.
- `commons-spring`: `UtcTimestampConversions` declares explicit auto-configuration ordering (`before = DataJdbcRepositoriesAutoConfiguration`, `afterName = {DataSourceAutoConfiguration, JdbcTemplateAutoConfiguration, DataSourceTransactionManagerAutoConfiguration}`) and accepts optional `JdbcDialect` and `ContentColumnCodec` via `ObjectProvider`; `RandomConfiguration` uses Spring `@Fallback` for import-order-independent back-off.
- `commons-crypto`: `LocalFileSealer` wraps `SecretStorageException` in `SecretSealException(SECRET_KEY_UNAVAILABLE, cause)` and rejects root `keyFile` paths.
- `commons-files`: `FileNames.isStrictName` rejects `< > " | ? *`; `OwnerOnly` uses same-`FileStore` ancestor probe fallback and restores directory modification time symmetrically after `deleteIfExists` using `toRealPath()`; `PortablePath` handles surrogate truncation internally and adds `Reason.SEPARATOR_IN_NAME`.
- `commons-process` and `commons-gradle`: `ToolProcess` wraps `ProcessScratch` errors in `RunFailure(false, ...)`; `SignJarTask` locates `jarsigner`/`jarsigner.exe` by capability detection.

### Breaking Changes and Migration Guide

During `0.y.z`, breaking cleanups are shipped directly in a minor version bump with 1:1 migration steps:

- `commons-database`: Removed `ColumnTypes.textType(int)`, `personTextType(int)`, and `longTextType()` → use `varcharType(int)`, `nvarcharType(int)`, and `clobType()`.
- `commons-database`: Removed the 2-arg `EncryptedRecords(ObjectProvider<SecretSealer>, ContentColumnCodec)` constructor and `content()` → use the 1-arg `EncryptedRecords(ObjectProvider<SecretSealer>)` constructor and manage `ContentColumnCodec` directly.
- `commons-database`: Removed `JsonRecords.withState`/`withRevision` → use `withEnum`, `withLong`, or `withBoolean`.
- `commons-database`: Removed `DatabaseFailure.MIGRATION_*` constants and `DdlSyntax.keepsCascade()` (`ON DELETE CASCADE` is always preserved).
- `commons-database` / `commons-spring`: Removed `@Component` from `ConnectedDialect`, `EncryptedRecords`, `GuardedWriteAdmission`, and `UtcTimestampColumns` → declare them explicitly as `@Bean` definitions.
- `commons-database`: Renamed transaction configuration beans (`storeJdbcClient`/`storeJdbc` → `databaseJdbcClient`, removed `@Qualifier("store")`, optional `AdvisedPackages`). Applications relying on non-public method interception on interface-implementing `@Service` beans must enable class-based proxying explicitly.
- `commons-files` / `commons-crypto` → `commons-base`: Moved `BoundedText` (from `commons-files`) and `TextDigests` (from `commons-crypto`; `citationDigest` removed) to `io.github.jaeseongs95.commons.base`. Deleted `ResolvedWritePaths`.
- `commons-migration`: Removed the direct `commons-crypto` dependency; removed `HistoryMigrator(Clock, String, Set<String>)` → use `HistoryMigrator(Clock, String)` or `HistoryMigrator(Clock, String, ColumnTypeOverrides)` (passing `SqlTarget` to `run(...)`); `SchemaMetadata` tightened unquoted SQL identifier matching by disallowing `$`.
- `commons-server`: Renamed `InstallationKeys` → `Ed25519Verifiers`.
- `commons-gradle` / `commons-test`: Renamed `BusinessDbPlugin` / `BusinessDbTests` → `DatabaseTestsPlugin` / `DatabaseTestsExtension` (plugin ID remains `io.github.jaeseongs95.commons.database-tests`), `BusinessDbTests.SharedBusinessDb` → `DatabaseTestsExtension.SharedDatabase`, `@Tag("business-db")` → `@Tag("database")`, and `TestDatabase.businessSchemas()` / `dropBusinessSchemas()` → `TestDatabase.managedSchemas()` / `dropManagedSchemas()`. Changed `TlsStandIn(Path, String, Function<Received, Reply>)` → `TlsStandIn(Path, Function<Received, Reply>)` and `TlsStandIn.Received(String, String, String, String)` → `TlsStandIn.Received(String, Map<String, List<String>>, String)` (use `received.header("Authorization")` or `received.header(<name>)`).
- `commons-files`, `commons-crypto`, `commons-process`, `commons-spring`: Removed `ProcessWatch.EndReason` (use `hasEnded()`), `OwnerOnly` `PRIVATE_FILE_REFUSED`, and Lombok `@Getter`/`@With` on public classes and exceptions; updated `GuardedWriteProperties` (`transactionManagerBeanName`) and made applicable public classes `final`.

## [0.3.0] - 2026-12-31

### Security

- `commons-database`: Tightened JDBC URL secret detection, per-driver option validation, weak cipher screening, and local certificate path checks.
- `commons-database`: Hardened the closed ANSI SQL compiler's input validation, resource limits, cross-engine portability guards, and timestamp range checks.
- `commons-migration`: Tightened `SchemaMetadata` SQL type, column default literal, session escaping mode, and index metadata validation.
- `commons-gradle`: Hardened timestamp authority URL validation in `SignJarTask` and reserved device-name validation for isolated test directories.
- Users on `0.2.1` or earlier are recommended to upgrade to `0.3.0` or later.

### Removed

- `commons-test`: Removed repository-specific test marker annotations (`VeridgerCase`, `VeridgerKind`) from the published public API (replaced with the test-only `org.veridger:ledger-test-adapter` dependency so consumers receive a product-agnostic artifact).

### Added

- `commons-database`: Added `SqlTarget` and `SqlFragmentSink` interfaces (`DatabaseProduct` and `ConnectedDialect` implement `SqlTarget`).
- `commons-database`: Added cross-DBMS index DDL and string-function hooks on `DdlSyntax` (`SortDirection`, `IndexColumn`, `IndexDefinition`, `IndexRef`, `createIndex`, `dropIndex(IndexRef)`, `escapesBackslashInStringLiterals`, `emitPosition`, `emitSubstring`, `emitOctetLength`).
- `commons-database`: Added `SqlDialect` dialect emission hooks (`castBigintType`, `castVarcharType`, `castTimestampType`, `timestampLiteral`, `emitPagination`, `fromTableLockHint`, `trailingRowLockClause`, `supportsOrderByNullsOrdering`, `dummyFromTable`).
- `commons-database`: Added the closed ANSI SQL compiler (`CommonSql`, `CompiledQuery` with strict `:named` parameter binding via `bind(Map)`, and `ConnectedDialect.compile`) supporting `CREATE/DROP INDEX`, `SELECT`, `INSERT`, `UPDATE`, `DELETE`, and ANSI expressions/functions, while rejecting vendor-specific syntax, comments, hints, stacked statements, positional `?`, and backslash string literals.
- `commons-migration`: Added `SchemaMetadata(Connection, String, DdlSyntax)`, `public static SchemaMetadata.forCurrentSchema(Connection[, DdlSyntax])`, and `SchemaMetadata.hasIndex(String, String)`.

### Changed

- `commons-database`: `Db2Ddl.position` and `Db2Ddl.substring` now emit `CODEUNITS32` string-unit clauses; `SqlServerDdl.emitOctetLength`, `emitSubstring`, and `emitPosition` normalize inputs to UTF-8 code points across `VARCHAR`, `NVARCHAR`, bound parameters, and non-UTF-8 collations; `SqlServerDialect.castVarcharType` emits `NVARCHAR(n)` to prevent multi-byte truncation.
- `commons-database`: `SqlDialect.validateIsoTimestamp` accepts years `0001`–`9999` and rejects year `0000` (MySQL/MariaDB `DATETIME` minimum year `1000` is documented in Javadoc).
- `commons-migration`: `SchemaMetadata` now delegates table-rebuild index DDL generation to `DdlSyntax.createIndex` and fails closed on unsupported catalog index definitions; `ScriptTranslator` translates plain `CREATE [UNIQUE] INDEX` statements via `DdlSyntax.createIndex`; `HistoryMigrator` wraps script translation `IllegalArgumentException` failures as `MigrationException(MigrationCode.FAILED)` and passes `DdlSyntax` to `SchemaMetadata`.
- Documentation: Published minimum supported versions for all 7 database products and aligned character-unit contracts across English and Korean documentation.

## [0.2.1] - 2026-12-30

### Security

- `commons-database`: Tightened JDBC URL option value validation across all supported database products (local file paths and `file:` URLs for certificate/keystore/wallet options, modern TLS 1.2/1.3 protocol and strong cipher enforcement, strict certificate hostname verification, and control-character/percent-encoded path checks), and expanded direct authentication secret detection in `JdbcUrlPassword`.
- `commons-migration`: Replaced metadata column default checks with a dialect-aware allowlist validator and normalized single-quoted defaults safely, while hardening SQL type-name validation against injected clauses.
- `commons-gradle`: Pinned the child `jarsigner` JVM locale and cleared conflicting JVM/locale environment overrides during JAR signing and verification, tightened reserved device-name validation in isolated test folder paths, and restricted the release workflow's staged publication filename pattern to valid Maven artifact combinations.
- Users on `0.2.0` or earlier are recommended to upgrade to `0.2.1` or later.

### Fixed

- `commons-database`: Removed unrecognized driver options and duplicate database-name aliases from `DatabaseConnectionConfig`; added symmetric support for `CallableStatement` named parameters (`String parameterName`) in `EmptyTextAsNullDataSource`.
- `commons-migration`: Expanded `SchemaMetadata` SQL type validation to accept multi-clause interval/timestamp types, PostgreSQL underscore/array types, and MySQL/MariaDB `ENUM`/`SET` definitions.
- `commons-gradle`: Prevented `SignJarTask` from overwriting or deleting the input unsigned JAR when `outputDirectory` resolves to the same file, and allowed decomposed Unicode combining marks (such as macOS NFD paths) in JAR signing and verification file paths.
- `commons-spring` and `commons-server`: Avoided duplicate cold-start catalog loads in `CatalogMessageSource` via `computeIfAbsent`, and computed `AttemptLimiter` window end timestamps before mutating tracked state for exception safety on extreme `Instant`/`Duration` inputs.

## [0.2.0] - 2026-12-30

### Security

- `commons-database`: Tightened JDBC URL validation, per-product connection option allowlisting, credential redaction, and transport policy enforcement across all supported database products.
- `commons-files`: Hardened directory traversal so non-plain directory entries (including symbolic links and reparse points) are not descended into.
- `commons-crypto`: Hardened secret sealing additional-data boundary validation, AES-256 key and IV length enforcement, key-read handling, and non-following file permission updates.
- `commons-process`: Hardened private scratch permission verification, process start-time comparison, and case-insensitive environment variable handling on platforms that ignore environment key case.
- `commons-spring`: Hardened message catalog locale handling with strict language validation, bounded caching, and pre-normalization scale guards.
- `commons-server`: Hardened signed JAR archive entry validation, monotonic attempt-limiter eviction, and HTTP request framing and content-type enforcement before body buffering.
- `commons-gradle`: Hardened isolated test folder ancestor-to-leaf path validation, JAR signing argument validation, signed JAR verification, and compiler warning and managed version checks; separated build and package publishing privileges with strict staged-artifact allowlisting in the release workflow.
- `commons-test`: Hardened Windows junction fixture creation and PostgreSQL test table cleanup identifier handling.
- Users on `0.1.x` are recommended to upgrade to `0.2.0` or later.

### Removed

- `commons-gradle`: Removed Sonar wiring (`io.github.jaeseongs95.commons.sonar-wiring`, `SonarWiringPlugin`, `BuildLogicCoverageCheck`, `CheckBuildLogicCoverageTask`, `ModuleOutputs.TEST_CLASSES`, `ModuleOutputs.classes(...)`) and its LGPL-3.0 Sonar dependencies.
- `commons-test`: Removed `PowerShellSession` and its JUnit launcher session listener.
- `commons-crypto`: Removed product-specific installation lifecycle APIs (`LifecycleCheck`, `LifecycleObjects`, `lifecycleObjects(...)`, launch record helpers) from `LocalPrivateStorage`.
- `commons-server`: Removed product-specific principal and scope types (`ViewScope`, `AuthenticatedPrincipal`, `ActivePrincipals`).

### Changed

- `commons-database`:
  - Aligned JSpecify `@Nullable` annotations under `@NullMarked` on `ContentColumnCodec`, `EncryptedRecords.open`/`columns`, `StoredValues.bind`, `TransactionMemo.get`, `DatabaseException.reasonOf`, `Utf8Size.Validator`, and `SqlMerge` (`set`, `insertOnly`, `upsert`, `insertIfAbsent`, `updateParams`, `insertParams`), and added `@Untainted` annotations across `ColumnTypes`, `DdlSyntax`, and `ConnectedDialect`.
  - Added parameterized `DdlSyntax.columnDefaultsQuery()` and `DdlSyntax.identityNextValueQuery()` overloads for bound metadata queries.
  - `SqlMerge` and `SqlStatement.orGroup` now reject blank identifiers, empty key/value sets, and negative counts; `SqlDialect.rowLimitOffset` rejects positional `?` placeholders; `StoredValues.bind` binds `Enum` values by `Enum.name()`.
- `commons-json`:
  - Replaced `CanonicalJson.integrityToken(JsonNode, ...)` with generalized `CanonicalJson.hmacSha256(ObjectNode, ..., String... excludedFields)` (migration: pass an `ObjectNode` and list excluded field names explicitly).
  - `StrictJson` additionally refuses coerced `DateTime` inputs.
- `commons-files`:
  - `BoundedText.fitting`/`ending` reject negative `max` and return `""` when `max == 0`; `ResolvedWritePaths` deeply copies inner candidate key sets; `PhysicalPathResolver.resolveCanonicalKey` annotates its parameter as `@Nullable Path`.
  - Dropped the `slf4j-api` runtime dependency (`FileLocks` uses `System.Logger`).
- `commons-crypto`:
  - Replaced `SecretSealException.code()` (`String`) with typed `SecretSealException.failure()` returning `SecretSealFailure` (`SECRET_KEY_UNAVAILABLE`, `SECRET_UNREADABLE`).
  - `SecretName`, `LocalFileSealer` `aadPrefix`, and additional-data entries reject `null` and NUL characters; `SegmentCipher` enforces 32-byte AES-256 keys and rejects `plainLength` values smaller than the framing overhead.
- `commons-process`:
  - Parameterized policy limits for consumer injection: removed `ProcessTree.KILL_GRACE`, `StreamOutput.HEAD_BYTES`/`TAIL_BYTES`, and fixed timeouts in `ToolProcess`; `ProcessTree.kill(Duration, ...)`, `ToolProcess.run(..., Duration killGrace)`, `ToolProcess.startStdio(..., Duration killGrace)`, and `ProcessOutput.of(..., int headBytes, int tailBytes, ...)` now require explicit arguments.
  - `ProcessWatch` implements `AutoCloseable` and replaces raw string reason constants with `ProcessWatch.EndReason` and `ProcessWatch.BindFailed.Reason`.
  - `ToolProcess.Finished.output` is non-null and defensively copied; `ProcessOutput.Kept` validates non-null arrays and consistent totals; `EnvironmentNames.ignoresCase` accepts nullable lookup functions.
  - Changed `commons-base` dependency from `api` to `implementation` and unified logging on `System.Logger` (dropped `slf4j-api`).
- `commons-spring`:
  - `UtcTimestampColumns.instant` returns `@Nullable Instant`; `NoUrlPassword.Check.isValid` and `AbsolutePath.Check.isValid` annotate their parameters as `@Nullable`.
  - Annotated `UtcTimestampConversions` with `@AutoConfiguration(before = DataJdbcRepositoriesAutoConfiguration.class)`.
- `commons-server`:
  - `AttemptLimiter` constructor requires an explicit `maxKeys` limit and validates strictly positive `allowed` and `window` values.
  - `AccessTokens.decoder` requires a `SignatureAlgorithm` (with optional separate `issuer` and `audience`); `AccessTokens.authentication` uses generic resolver/factory callbacks.
  - `HeaderTimeoutHttpClient` delegates JDK 25 `HttpClient` lifecycle methods (`close`, `shutdown`, `shutdownNow`, `awaitTermination`, `isTerminated`, `newWebSocketBuilder`) and validates positive timeouts.
- `commons-migration`: `MigrationScript` validates positive version and non-null components with defensive byte copying; `MigrationTarget` validates SQL identifier syntax.
- `commons-gradle`: `ModuleOutputs` returns stable `Configuration` types; eliminated `@Incubating` Gradle API usage across plugins and build scripts; `JavaConventionsPlugin` supports `<prefix>.coverage.modules` and `<prefix>.coverage.excludedModules` for heterogeneous multi-module builds.
- `commons-test`: Aligned `@Nullable` annotations on `Overlap`, `TlsStandIn.Received`, `ChildJvm.Builder`, and `ReversedContent`, and aligned `TestSealer` with `SecretSealFailure`.

### Fixed

- `commons-database`: Fixed temporary `Clob` cleanup, empty `Reader` `NULL` symmetry, and `NClob`/3-arg `setObject` handling in `EmptyTextAsNullDataSource`; fixed `JdbcUrlPassword` authority boundary and Oracle pattern detection; fixed non-public unencrypted record access in `EncryptedRecords`; fixed idempotent `setNotNull`, empty column lists, and quoted identifiers across dialects; fixed `DatabaseClock` transaction rollback and `DatabaseException` deserialization.
- `commons-migration`: Fixed `ScriptTranslator` SQL lexer boundaries for literals, comments, and ANSI `TIMESTAMP` (including `WITH LOCAL TIME ZONE` and parenthesized precision) literals; fixed `SchemaMetadata` `NVARCHAR`/`NVARCHAR(MAX)`/`VARBINARY(n)` type mapping, metadata validation, and lazy single-pass parameterized metadata lookup in `HistoryMigrator`; fixed rollback and suppressed-exception handling.
- `commons-files`: Fixed `OwnerOnly.kindOf` on dangling links, `PathText.overlaps` on root paths, `PortableGlob` range-end validation and escaping, `AtomicFiles` atomic replacement and root-path guards, and `CaseSensitivity.sameVolume` fail-closed behavior.
- `commons-process`: Fixed `ProcessTree.kill` busy-spin when the current process is present and `ProcessTree.end` when sparing the root; fixed `ToolProcess` temp-file cleanup without `deleteOnExit` and idempotent `Stdio.close()`; fixed `LogFile` negative limits, `StopDeadline` snapshot race, and `ProcessOutput` reader release.
- `commons-spring` and `commons-server`: Fixed `CatalogMessageSource` non-finite numbers, `BigDecimal` normalization, and null numeric arguments; fixed `BodyDeadline` timeout coordination without blocking `ForkJoinPool.commonPool()`.
- `commons-gradle` and `commons-test`: Fixed `HeapLedgerPlugin` owner naming and Pitest minion heap accounting; fixed `HeapLedger`, `HeapReservationService`, and `HeapBudget` cleanup, overflow, and validation; fixed `BusinessDbTests` partitioned task lane resolution; fixed MySQL lock-wait table-lock filtering in `SessionQueries`; fixed cleanup and exception handling in `Overlap`, `AccessDenials`, `TestDatabase`, `ScarcePool`, and `TlsStandIn`; fixed Windows temporary directory cleanup in Gradle tests.
- Build and docs hygiene: Removed redundant `@NonNull` annotations and unused `jgit` catalog entry, normalized `dev/test-db/compose.yaml` healthcheck syntax, added `SECURITY.md`/`SECURITY.ko.md` and `docs/README.md`/`docs/README.ko.md`, fixed `LICENSE` LF endings and Javadoc doclint warnings, and added SPDX headers to build scripts.

## [0.1.2] - 2026-12-29

### Security

- `commons-process`: Hardened process request diagnostics and validation errors so configured environment variable values are redacted instead of being exposed in logs or error messages.
- `commons-server`: Hardened signed JAR verification so release metadata is read from a single verified archive inspection.
- `commons-server`: Hardened HTTP request body size enforcement so incoming request bodies are consistently checked against the configured limit regardless of framing headers.
- Users on `0.1.0` or `0.1.1` are recommended to upgrade to `0.1.2` or later.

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

[Unreleased]: https://github.com/jaeseongs95/jaeseongs95-commons/compare/v0.5.2...HEAD
[0.5.2]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.2
[0.5.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.1
[0.5.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.0
[0.4.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.4.0
[0.3.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.3.0
[0.2.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.2.1
[0.2.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.2.0
[0.1.2]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.2
[0.1.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.1
[0.1.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.0
