# Changelog

All notable changes to this repository are documented here. The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning 2.0.0](https://semver.org/).

**English** | [한국어](CHANGELOG.ko.md)

## [Unreleased]

This release changes public APIs. Read **Changed** and **Removed** before you upgrade from 0.5.2.

### Added

- Fifteen Java modules. There are now 26 published modules.
  - `commons-secure-files`: owner-only files and folders, pinned folders, access lists, private temporary folders, `OwnFiles`, `FileLanding`, `PrivateRecordFolder`, `AclSnapshot` and `AclAccess.keepOutInherited`.
  - `commons-http`: one deadline per exchange with an idle guard, bounded downloads, pinned GET requests, public address checks, `CallerNetwork` and `GitHubLatestRelease` (only this one needs Jackson). `PinnedHttpGet` needs `httpclient5`, which you declare.
  - `commons-spring-database`: the Spring and Spring Data parts that need a database (they were in `commons-spring`), `AggregateUpdates` (`update` and `updateExisting`, which fails where there is no row to change, also without a version), `ValueConverters`, `ValidatingBeforeConvert`, `UsedKeys` (`consume`, and `isUsed`, which asks without recording) and other conditional statements over tables that the application names (`store`), and idempotent and background calls (`work`).
  - `commons-test-database`: database test support with a database of its own for each test, H2 leases, `HeldTransaction`, `HeldWork`, `DefaultTestDatabaseProfile`, `@EnabledOnDatabase` and `@DisabledOnDatabase`. `TestDatabases.copyOfKept` leases a copy of a kept or restored database, `LockWaits.startBehind` starts a task behind the transaction of the caller, and `TestDatabaseSettings.password()` and `applicationPassword()` read the passwords of the settings.
  - `commons-test-browser`: headless Chrome, Chromium, Edge and Firefox for tests, and page checks over every screen and window (`audit`). A `DevToolsBrowser` page can have a virtual passkey authenticator (`addVirtualAuthenticator`, `removeVirtualAuthenticator`) and clear the cookies of its own context (`clearCookies`), a `Screen` can name the errors it makes on purpose (`expecting`), and `WalkRules.withoutNavigationScreen` presses the navigation on every screen.
  - `commons-test-rules`: ArchUnit and source rules, also for scripts, documents, workflows, SQL files and the Gradle wrapper. A rule that finds nothing to check fails. `DocumentRules.brokenLinks` also reports an anchor on a link to a folder, `ScriptSource.silentCatchesOfMarkup` answers the number of handlers it read beside the ones that hide a failure, and the source rules of `PrincipleRules` key a finding by the path of its file below the roots, not by the file name. `SqlRules.writesTo` and `changesTo` read a source or files and answer `Write(verb, table)`, also for a list of tables of a `DELETE`, a conflict clause appended later, joined strings, every builder of `SqlMerge.into` and the upsert and insert methods that you name (`SqlRules.WriteCalls`); `SqlRules.appendOnlyTables` reads the grants. `MessageArguments.check` takes several code enums and answers the places it counted with those that have too few arguments. `ImageRules` reports an `image:` without a value on its line. `CodingScan` names the files that may catch a broad type by their path below the roots. `brokenLinks` takes an anchor on a file that is no Markdown only when it names lines of it. `ScriptRules.differingLines` compares lines that two scripts carry without a name, `PrincipleRules.textInSources` refuses a text with an allow list by path, `ScriptSource.withoutMarkupComments` takes the comments out of markup, and `SourceRules.operatingSystemDetection` also reads shell, PowerShell and Groovy build scripts and finds what asks a shell or Gradle for the platform.
  - `commons-test-spring`: test tools for servlets and Spring applications (a MockMvc browser, Inertia pages, passkey ceremonies, cookie sessions and more). Declare the Spring modules that the tools you use need.
  - `commons-test-report`: test results and their merging, JUnit XML, JaCoCo, Cobertura and lcov coverage and bounded gzip.
  - `commons-segment-store`: `SegmentStore`, an append-only store of encrypted files.
  - `commons-oauth`: sign-in with PKCE, a private token cache, remote keys at checked public addresses and the verification of RS256, ES256 and EdDSA tokens.
  - `commons-mcp`: a Streamable HTTP server transport, tool schemas, argument binding, registration and the parts a client needs. Spring Web MVC and the servlet API are needed only by the server.
  - `commons-cli`: a frame for command line programs.
  - `commons-resident`: a program that stays running for one user: single instance, local connection, installed copies, start at sign-in and an MCP stdio bridge.
  - `commons-java-source`: reads Java source and finds its tests without compiling it.
  - `commons-install`: managed files, snapshots, settings documents, systemd units, WinSW configurations, Windows scheduled tasks, AOT caches and health checks.
  - Run a program that uses `commons-secure-files`, `commons-segment-store`, `commons-oauth`, `commons-resident` or `commons-install` with `--enable-native-access=ALL-UNNAMED`.
- `commons-base`: `CanonicalText`, `VisibleText`, `VisibleLines`, `NaturalOrder`, `WebAddress`, `LocalAddress`, `RedirectUris`, `XmlReaders`, `TimeBudget`, `DurationText`, `TextEdits`, `RepositorySlug`, `LineInput`, `Utf8Lines`, `SecretInput`, `SideBySide`, `NameValues`, `KeyValueLine`, `Patch`, `Token`, `FilterValues`, `WholeNumbers`, `CursorCodec`, `Page`, `PhraseCatalog`, `Deprecation`, `Keysets`, `FramedText`, `Fingerprints`, `Reorder`, `Batches`, `CalendarRange`, `RevisionedSnapshot`, `UniqueCodes`, `RandomText`, validation constraints and `PropertyPaths`, `Digests.stream`, `copy` and `textBytes`, and `FrozenValues.shallowList` and `shallowMap`.
- `commons-json`: `CanonicalJson.of(JsonNode, CanonicalText.Options)`, `StrictJson.Strictness`, `FieldSelection` and `NullMeansAbsent`.
- `commons-files`: `AccessPolicy`, `PathProtection`, `Exposure`, `FileKind`, `PathGuards`, `FolderRemoval`, `FileModes`, `PosixAccess`, `FileLocks.lock` with a time limit, `AtomicFiles.write`, `Retry.whileDenied`, copies of growing files, protected copies, folder moves, `ChecksumManifest`, `ReportSources`, `JarManifests`, `PathForms`, `PlainFile` and `Reconciler`.
- `commons-crypto`: `Ed25519`, `Ed25519Jws`, `SshSignatureVerifier`, `KeyFiles`, `LocalPrivateStorage.writeSecret` and `repair`.
- `commons-process`: `ToolRunner`, `ShellWords`, `WindowsPrograms`, `WindowsCommandLine`, `ProcStat`, `ProcessAccount`, `Environment.removingPrefixes`, `ProcessIdentity.of` and `running`, `ProgramLocator.onPath`, `allOnPath` and `currentJava`.
- `commons-database`: H2 memory databases, `InLists`, `TableLocks`, `IdentifierCollation`, keyset paging (`KeysetOrder`; the ids can go against the times, as in `created_at DESC, id ASC`), `LIKE` patterns and keyword search (`KeywordSearch.condition`, and `sql` for the text of the condition without values), `ReadProbes`, `ConnectionSettings` (its schema is refused on MySQL, MariaDB and SQL Server), `UrlCheck`, drivers pinned by SHA-256, `SqlMerge.increment` and `insertAllIfAbsent`, `AllowList`, `ConstantParameters`, `SqlClauses`, `BatchCounts`, `SqlDialect.anyRowsLimit` and `statisticsRefresh`.
- `commons-migration`: `HistoryMigrator.prepare`, `readHistory` and `verify`, accepted digests, a typed history, a per-attempt `AttemptBody`, `UpgradeFloor`, `ScriptCatalog` and `GrantScript`.
- `commons-spring`: settings file loaders with a readable startup failure (the application registers them), secret option names, deprecated settings warnings, prompted credentials, an isolated environment, and in `web` and `web.inertia` the server side of browser screens. Spring Web MVC and the servlet API stay optional.
- `commons-server`: CSRF rules (`csrf`), OAuth 2 and OpenID Connect parts (`oauth2`), re-authentication (`reauth`), passkey relying party settings (`webauthn`), `DelayBudget`, `DelayedSignInFilter`, `SuccessLimiter`, `LoopbackListener`, `SealedTickets` and more.
- `commons-test`: in-memory and fault-injecting file systems, a mock OIDC provider, a software passkey, HTTP stand-ins, `LogCapture` (needs Logback in the test), `MutableClock`, `Parallel`, `ChildProcesses`, `ChildJvm` input and separate error output and more. `TlsStandIn` also takes the password of its key store.
- `commons-gradle`: the plugins `test-conventions`, `test-isolation`, `compiler-checks`, `coverage`, `coverage-aggregate` (`jacocoAggregateReport` over all modules), `test-time-summary`, `third-party-notices`, `trusted-artifacts` and `runtime-classpath`. Test suites and tag splits (`testSuites.suite` and `split`, `-P<prefix>.test.forks`). `database-tests` takes `maxParallelForks`, `maxParallelTasks` and `-P<prefix>.test.database.connections`. `mutation-testing` has a `mutationTesting` extension. The plugin `script-assembly` with `AssembleScriptTask` assembles sh and cmd installers from a template and shared fragments: release signature and digest checks, HTTPS-only download of release files (`release-fetch`), a temporary folder of its owner that is removed at the end (`private-stage`), link-free paths, `JAVA_OPTS` words and a loopback health check.
- The npm package `@jaeseongs95/commons-web` (`node/`), released with tags `node-vX.Y.Z`. Entries: `.` (functions without screen parts), `./ui` (screen parts that take their link, device and texts of the application from a `UiProvider` and arguments), `./inertia` (kept pages, forms, questions, re-authentication and page loading, started by `startConsole`), `./console` with `./console/phone`, `tablet` and `desktop` (lists, filters, table, search and the frames of the pages, drawn from a `Frame` of the application; the search keeps no more earlier choices than the application allows), `./vite` (texts from JSON files and Java `.properties` bundles, a theme script before the first paint, precompressed build files, on-disk path case) and `./testing` (a jsdom setup `prepareDom`, a page harness over Inertia, a stand-in for IndexedDB, color and view checks and `walkRules`; it needs vitest, `@testing-library/react` and `@testing-library/user-event`). `Paging` carries `firstHref`, and `ListPager` leads an empty page without a page before it to the first page; `Status` and `Badge` take the value of a state and write it as `data-state`.
- The Python package `jaeseongs95-commons-repo` (`python/`), shell scripts (`shell/`), composite actions and the reusable workflow `build-then-publish.yml` for repository tools: commit hygiene, release note links, SonarQube criteria and badges. A local `commit-msg` hook installs the package from a git address pinned to a commit hash ([python/README.md](python/README.md)).
- Pull requests are built on Linux and Windows, and the database tests run on six server products and on H2.

### Changed

#### Behavior

- Canonical JSON refuses unpaired surrogates, integers beyond 2^53-1 (choose `CanonicalText.Numbers.ROUND` to round) and trees that are nested too deeply.
- `Digests` of a text with an unpaired surrogate gives another value: the half is no longer replaced by `?`. Compute stored values of such texts again.
- The strict mapper of `StrictJson` reads `java.time`, `Date` and `Calendar` values from JSON strings only. `Json.MAPPER` refuses an object that has one name twice.
- `SecretValue.of` and `fromJson` refuse a text with an unpaired surrogate. An empty text in a request is still read as an empty value.
- `FrozenValues.freeze*` refuses keys or elements that become equal once frozen, and values nested deeper than 256.
- File name checks refuse more names (see **Fixed**). Access list entries that only allow metadata are not reported as exposure.
- Every exception rolls a transaction back, checked exceptions too.
- A new pool has auto-commit off, so write inside a transaction. An empty text is written as `NULL` on Oracle only. To keep the old behavior use `withAutoCommit(true)` and `withEmptyTextAsNull(true)`.
- A new pool checks the product and its version, the encoding and UTC. The JVM needs `-Duser.timezone=UTC`.
- A commit that times out or fails for an unknown reason is reported as result unknown.
- A column type override with two arguments for a length type, or with a scale above the precision, is refused.
- `PoolOptions` refuses a keepalive time from 1 to 29999 ms; give 0 (off) or 30000 and more.
- With `DatabaseTransactionConfiguration`, a `@Transactional` method that would run without a transaction fails the start: a private or static method, and a method that is not public on a bean without a class based proxy.
- `SqlStatement.limit` needs an `ORDER BY` and a parameter of the accepted shape, else `IllegalArgumentException`.
- Migrations:
  - The runner makes its own transactions and refuses to run inside one.
  - On a database whose DDL commits at once, a run locks the table `<table>_lock` over a second connection: the data source must give two connections at the same time, and a migration table name has at most 51 characters.
  - Every file of a script folder and of its subfolders must be named `V<number>__<name>.sql`; they share one numbering, and an empty or missing folder fails. 0.5.2 passed over files with other names.
  - A failed-only version whose file is missing is refused, and so is a success followed by a failure. Only a database whose DDL commits at once, run by 0.5.2, can hold a `FAILED` attempt after a `SUCCEEDED` one: list them with `SELECT version, attempt, outcome FROM <table> ORDER BY version, attempt`, check that the schema has what the script makes, then delete the `FAILED` row of the higher attempt.
  - A new history table names its primary key `pk_<table>`. Existing history tables are read as they are.
- A new pool with `minimumIdle` 0 holds the connection it was opened with until the idle timeout.
- Gradle: `<prefix>.test.cpus` and the numbers of the heap ledger that are no valid numbers are refused with the name of the property.
- `CatalogMessageSource` translates resolvable arguments, and refuses duplicate keys, values that are not text and an empty file.
- `BodyGuardFilter` needs `tomcat-embed-core` for a form `POST` without a length.
- A refusing `LocalPrivateStorage` does not read a secret from a folder that others can use.
- Test support in `commons-test`: `LinkFixtures` link methods fail instead of skipping (`...OrSkip` variants skip). `GitFixtures` fails without git and passes no `GIT_*` variable. `ChildJvm` removes `CLASSPATH`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS` and `JDK_JAVA_OPTIONS` from children, needs a positive timeout, and `run()` without input ends the input of the child at once. `TlsStandIn.close()` throws `AssertionError` when an answer failed. `TestSealer` (now in `commons-test-database`) throws `NullPointerException` instead of `IllegalArgumentException` for a `null` argument.
- Gradle: tests run in random order (seed `-P<prefix>.test.seed`), in UTC and UTF-8, and get no pipeline token. `<prefix>.test.timeZone` changes the zone, and `<prefix>.test.withheldEnvironment` adds names that tests do not get.
- Gradle: a switch such as `-P<prefix>.coverage`, `.test.failFast` or `.test.parts` must be `true` or `false`, and a heap property that is no size fails at configuration.
- Gradle: `SignJarTask` runs every time it is asked for. A relative driver path is read from the root folder.
- Gradle: `database-tests` no longer turns on JUnit extension autodetection. Set `junit.jupiter.extensions.autodetection.enabled=true` yourself if an extension of yours relies on it.
- Gradle: `database-tests` and `mutation-testing` no longer apply `java-conventions`. Apply it yourself if you need it.
- Gradle: `mutation-testing` applies PIT only when the run asks for `pitest` (full task name) or passes `-Ppitest=true`, and `commons-gradle` no longer brings PIT. Add `id("info.solidsoft.pitest") version "..." apply false` to your `plugins` block.
- Publishing runs the same checks first, does not run for prereleases, and can resume after a partial upload.

#### API changes: how to move

**`commons-base`**

| 0.5.2 | Now |
|---|---|
| `Timestamps.format/toTimestamp/toTimestampOrNull` (static) | `new Timestamps(ChronoUnit.MILLIS).format(...)` and so on. `parse`, `toInstant` and `toInstantOrNull` stay static |

**`commons-json`**

| 0.5.2 | Now |
|---|---|
| `CanonicalJson.number(value)` | `CanonicalText.of(value)` |
| `CanonicalJson.hmacSha256(ObjectNode, byte[], ...)` | `hmacSha256(JsonNode, byte[], ...)` (source compatible; recompile) |
| `StrictJson.of(mapper)` | `StrictJson.of(mapper, StrictJson.Strictness.ALL)`. `ALL` also refuses unknown properties and duplicate names |

**`commons-files`**

| 0.5.2 | Now |
|---|---|
| `OwnerOnly` static methods, `Kind`, `Problem`, `RefusedException` | `new OwnerOnly(AccessPolicy.ownedBy(owner, OwnerCheck.ONE_OF_OWNERS), AdministratorEntries.KEEP_EXISTING)` with `creation`, `inspect`, `enforce`, `repair` and `settleNew`; `FileKind.of`, `Exposure`, `ExposedPathException`, `PathGuards.LinkException` |

**`commons-crypto`**

| 0.5.2 | Now |
|---|---|
| `new LocalPrivateStorage(prefix[, strict])`, `LocalPrivateStorage.strict(prefix)` | `new LocalPrivateStorage(protection, ReadCheck.REFUSE or NONE, maxBytes, PinnedDirectory::fileKey)`. `protection` is for example the `OwnerOnly` above; `PinnedDirectory` is in `commons-secure-files` |
| `PrivateStorage.createFile`, `createDraft` (also in `LocalPrivateStorage` and `TestPrivateStorage`) | `writeSecret(file, bytes, AtomicFiles.Existing.NOTHING)`. For an empty file use `OwnFiles.createFile` of `commons-secure-files` |
| A `PrivateStorage` implementation | Also implement `writeSecret(Path, byte[], AtomicFiles.Existing)` |
| `SecretStorageFailure.PRIVATE_STORAGE_USER_UNKNOWN` | Gone. New: `PRIVATE_STORAGE_NOT_OWNED`, `PRIVATE_STORAGE_EXPOSED`, `PRIVATE_STORAGE_TOO_LARGE`, `PRIVATE_STORAGE_WRONG_LENGTH` |
| `SegmentCipher.seal/open(byte[] key, String storageKey, ...)` | `seal/open(SecretKey, byte[] aadPrefix, ...)` with `new SecretKeySpec(key, "AES")` and `SegmentCipher.aadPrefix(storageKey)`. The stored bytes do not change |
| `SegmentFiles` | `SegmentStore` of `commons-segment-store`; `FileModes.makeReadOnly` and `makeWritable` of `commons-files`. `makeWritable` now adds only the owner's write bit. The file words of `SegmentException.reason` are now `SegmentStoreException.detail()` |

**`commons-process`**

| 0.5.2 | Now |
|---|---|
| `ToolProcess.Request`, `run(request, home, prefix, killGrace)` | `ToolProcess.Command.of(command, timeout, grace, endWait)` with `run(command)` |
| `withInput` | `withStdin(Stdin.bytes(...))` |
| `limitedTo` | `Capture.bytes(max, Overflow.FAIL or KEEP_HEAD)` with `withOutput` |
| A `null` environment value | `Environment.without(name)` |
| `Stderr`, `Outcome`, `Finished`, `TimedOut`, `Overflowed`, `StreamOutput` | `Capture` and `Result` (`exitCode`, `timedOut`, `overflowed`, `survivors`) |
| `startStdio(command, ...)`, which gave the child only the stated variables | `start(Command.of(...))`, which inherits the whole environment. For the former behavior set `Environment.empty().setting(...)`. `Stdio.end()` returns the processes that survived |
| `ProcessTree.sample()` | `look()` |
| `ProcessTree.kill(grace[, cap])` returns `boolean` | `end(grace, wait[, cap])` returns the survivors. An empty list is success |
| Static `ProcessTree.end(...)`, `ProcessTree.Processes` | `ProcessTree.empty().spare(...)`, `add`, `end` |
| `new ProcessOutput.Kept(head, tail, total, logTruncated)` | Also pass `readFailure` |
| `LogFile.create(path, limit)` | Same call after recompiling. It now takes file attributes and makes an owner-only file by default |

**`commons-database`**

| 0.5.2 | Now |
|---|---|
| `SqlMerge.into(table)` | `into(SqlTarget, table)`. Names are `[A-Za-z_][A-Za-z0-9_]*`; a table may have `schema.`; duplicate columns are refused |
| `upsert(JdbcClient, bind)` | `upsert(JdbcTemplate, bind)` inside a Spring transaction |
| `int insertIfAbsent(JdbcClient, bind)` | `boolean insertIfAbsent(JdbcTemplate, bind)` |
| `SqlMerge.existsSql()` | Removed |
| `new JdbcDrivers(name)` | `new JdbcDrivers(name, DriverCopies.temporaryFiles())`. The class is `final` |
| `JdbcDrivers.find(jar, className)` | `load(DriverRequest)`; `describe(jars, className, url)` |
| `new DataSourceFactory(drivers, isolation, storage, settings)` | `new DataSourceFactory(isolation, settings)` and `new ConfiguredDataSources(drivers, storage, factory)` |
| `factory.create(config[, options])`, `factory.direct(config)` | `configured.create(config, options)`, `configured.direct(config)` |
| `PoolOptions` with 6 components | 10 components; `verifyEncoding` is now part of the set `checks`, and `connectionInitSql` is the last one. Start from `PoolOptions.defaults()` |
| `DataSourceFactory.verifyEncoding(Connection)` | `verifyEncoding(DataSource)`, returns `EncodingAnswer` |
| `verifyPageSize(Connection, bytes)` | `verifyPageSize(DataSource, bytes)` |
| `DatabaseClock.requireUtc(Connection, clock)` | `requireUtc(DataSource, clock[, tolerance])`, one minute by default |
| `Optional<String> SqlDialect.databaseTimeProbe()` | `String` |
| An own `SqlDialect` implementation | Also implement `sessionIdQuery()` and `blockedSessionsQuery(long)` |
| `DdlSyntax.Column(name, definition, type)` pattern | A fourth component `trailing` |
| `DatabaseConnectionConfig.ownerPasswordRef()`, `driverPath()` never `null` | Both may be `null`, for an H2 memory database |
| `DatabaseFailure` | New: `DB_DRIVER_DIGEST_MISMATCH`, `DB_VERSION_TOO_OLD`, `DATABASE_COLLATION_INSENSITIVE` |
| `EncryptedRecords` binding any component | It binds `String`, `UUID`, whole numbers, an enum (by name) and a record of one component, one column per component. Seal again, with 0.5.2, the rows that were bound to another type or to an enum with its own `toString` |

**`commons-migration`**

| 0.5.2 | Now |
|---|---|
| `new HistoryMigrator(clock, name[, overrides])` | `new HistoryMigrator(dataSource, clock, MigrationOptions.of(name, new Timestamps(ChronoUnit.MICROS)).withColumnTypes(overrides))` |
| `run(connection, target, scripts)` | `migrate(target, scripts)`, returns the scripts it applied |
| A `SqlTarget` argument | `options.withTarget(target)` |
| `ScriptExecutor`, `ScriptRun`, `TimestampBindings` | `migrate(target, scripts, (attempt, statements) -> ...)`. `statements.sql()` is the text and `statements.run(part)` runs a part of it: to bind a value, run the part before the statement, then your own statement in `statements.unit(...)`, then the part after it |
| `PendingGuard`, `TargetPendingGuard` | Check `readHistory(target)` and its `pending(...)` before `migrate` |
| `ClaimCheck`, `AttemptView` | Check after `migrate` returns what another runner applied; a body does not run for it |
| `SQLException`, `CommitOutcomeUnknown` | `MigrationException`; code `COMMIT_OUTCOME_UNKNOWN` |
| `MigrationScript.load(location)` | `load(resolver, folder)` |
| `MigrationCode` | Seven new constants: `PENDING`, `RECORDED_FAILED`, `COMMIT_OUTCOME_UNKNOWN`, `DUPLICATE_VERSION`, `FILE_NAME`, `CONCURRENT_RUNNER`, `UPGRADE_PATH`. Exhaustive `switch` must add them |

**`commons-spring` → `commons-spring-database`**

| 0.5.2 | Now |
|---|---|
| `commons.spring.AggregateInserts`, `EntityConverters`, `GuardedWrite`, `GuardedWriteProperties`, `UtcTimestampColumns`, `UtcTimestampConversions`, `CommonsDatabaseTypeProperties`, `CommonsDatabaseTypesAutoConfiguration` | Same names in `commons.spring.database`, module `commons-spring-database` |
| `AggregateInserts.insertNew(x)` | `insert(x)` (returns the stored object) or `insertAll(list)` |
| `new UtcTimestampColumns()`, `converters()`, `toColumn()` | Pass a `Timestamps` to each |
| `UtcTimestampColumns.useUtcAsTheJvmZone()` | `DatabaseClock.useUtcAsTheJvmZone()` of `commons-database` |
| `EntityConverters.of(codec)` | `of(codec, timestamps)` |
| `UtcTimestampConversions` | Needs a `Timestamps` bean |
| `GuardedWriteAdmission` (`@Import`) | `@EnableGuardedWrites` |
| `GuardedWriteAdmission.ORDER` | `GuardedWrite.ORDER` |
| `new GuardedWriteProperties(permits[, name])` | `(permits, maxWait[, name])`. `maxWait` is required |
| Bean names `secureRandom`, `idGenerator` (`RandomConfiguration`, still in `commons-spring`) | `commonsSecureRandom`, `commonsIdGenerator` |

**`commons-server`**

| 0.5.2 | Now |
|---|---|
| `AccessTokens.decoder(keys, algorithm, issuer, ...)` | `decoder(keys, algorithm, types, issuer, ...)`. For RFC 9068 use `new JwtTypeValidator("at+jwt", "application/at+jwt")` |
| `new AttemptLimiter(clock, ...)` | `new AttemptLimiter(System::nanoTime, ...)` |
| `new BodyGuardFilter(max, unguarded, [types,] refusals)` | `BodyGuardFilter.of(new BodyGuardFilter.Settings(max, contentTypes, unguarded, maxFormParameters), refusals)`, or `Settings.json(max)` |
| `Refusals.refuse(request, response, status, reason)` | A last parameter `@Nullable String detail` |
| `Reason.CONTENT_TYPE_NOT_JSON` | `CONTENT_TYPE_UNREADABLE`, `CONTENT_TYPE_NOT_ACCEPTED`, `CHARSET_UNSUPPORTED`; also new `FORM_INVALID` |
| `BodyGuardFilter.doFilterInternal` override | The class can be extended, but this method is `final`. Override `limit(request)` |
| `new Challenges(clock, lifetime)` under one second | `IllegalArgumentException` |
| `Challenges.read(text, purpose)` | `consume(text, purpose, firstUse)`: `firstUse` answers whether the challenge was not used before |

**`commons-test`**

| 0.5.2 | Now |
|---|---|
| `ForeignAccess.grant(path)` | `grantReadWrite(path)` (the same) or `grantRead(path)` |
| `new ChildJvm.Result(exitCode, output)` or a pattern of it | Also `error` and `inputNotTaken` |
| `FileNames.assumeMakeable` | `MakeableNames.assumeMakeable` |

**`commons-gradle`**

| 0.5.2 | Now |
|---|---|
| Property `test.classOrder` | Gone. Order is random; set `-P<prefix>.test.seed` to repeat a run |
| `databaseTests.separateTest(task, tag)` | `testSuites.split("databaseTest", task, tag) { }`. The split takes the lane of `databaseTest`; state `databaseTests.lanes` for it to keep lane 1 |
| `databaseTests.runsOnTheDatabase(Test)` | `runsOnTheDatabase("suite", ...)` |
| `SignedJars.requireSameContent` | `verifySameContent` |
| `JavaConventionsPlugin.executionFiles` | `CoveragePlugin.executionFiles` |
| `ModuleOutputs.COVERAGE_TASKS` | `ModuleOutputs.TEST_TASKS` |
| `HeapLedgerPlugin` counting PIT by itself | `mutation-testing` counts it. A build that applies PIT alone must call `HeapLedgerPlugin.claim` |

#### Dependencies

Declare what you used only because another module brought it.

| Module | Change since 0.5.2 |
|---|---|
| `commons-base` | Jackson annotations are now for compiling only |
| `commons-crypto` | `commons-files` is now `api` |
| `commons-database` | Adds `commons-secure-files` |
| `commons-migration` | `commons-base` is now `api` |
| `commons-server` | No longer brings Spring Security Web, Spring Security OAuth2 JOSE or the Actuator auto-configuration. Adds `commons-http`. Declare `spring-security-web`, `spring-security-oauth2-jose` for `AccessTokens`, and `spring-security-oauth2-client` with `jackson-databind` for `server.oauth2` |
| `commons-spring` | No longer brings `commons-database`, Boot auto-configuration, Spring Data JDBC, Spring AOP, AspectJ or Spring Web MVC. `commons-base` is now `api`. Declare `commons-spring-database` or the Spring modules you use |
| `commons-test` | No longer brings `commons-database`, `commons-migration` or HikariCP. Use `commons-test-database`. Adds `commons-process` and `commons-secure-files` |
| `commons-gradle` | Adds `commons-base` and `commons-files`; no longer brings PIT |

### Removed

| 0.5.2 | Replacement |
|---|---|
| `commons.server.StableVersion` (`BigInteger`, `of(Matcher)`) | `commons.base.StableVersion` (`int`, up to nine digits a part) |
| `commons.process.Utf8Boundary` | `commons.base.Utf8Boundary` |
| `commons.database.JdbcUrlPassword` | `commons.base.JdbcUrlPassword` |
| `StoredValues.randomHex`, `randomBase64Url` | `commons.base.RandomText.hex`, `base64Url` |
| `commons.json.ImmutableValues` `list`, `map` | `FrozenValues.shallowList`, `shallowMap` |
| `ImmutableValues` `json`, `jsonMap` | `ImmutableJson.freeze`, `freezeMap` |
| `commons.server.Ed25519Verifiers.verifies(key, message, signature)` | `Ed25519.publicKey(key)` then `Ed25519.verifies(publicKey, message, signatureBytes)` |
| `commons.server.ReleaseJarSignature`, `JarSignatureException` | Same names in `commons.crypto` |
| `commons.server.BodyDeadline` with `passed()` | `commons.http.Deadline.after(time).guard(body)`; a late read throws `HttpTimeoutException`; a zero time is refused |
| `commons.server.HeaderTimeoutHttpClient` | `commons.http.HeaderTimeoutHttpClient` |
| `HeaderTimeoutHttpClient.restClient` | `commons.server.HeaderTimeoutRestClients.restClient` |
| `commons.test.database.*` in `commons-test` | `commons-test-database`, see below |

**Database tests (`commons-test-database`).** The static `TestDatabase` and the automatically found `TestDatabaseExtension` are gone. A test method or `@BeforeEach`/`@AfterEach` method of a `@DatabaseTest` class takes a `DatabaseLease` parameter, and gets a migrated database.

| 0.5.2 | Now |
|---|---|
| `TestDatabase.config()`, `config(n)`, `product()`, `dataSources()`, `dataSources(isolation)`, and `TestDatabaseExtension.dataSources(...)` | `lease.config()`, `config(n)`, `product()`, `dataSources()`, `dataSources(isolation)` |
| `TestDatabase.pool()`, `TestDatabaseExtension.pool()` | `lease.owner()` or `lease.application()`; `lease.newPool(size, initSql)` |
| `TestDatabase.connect()` | `TestSql.connect(lease.owner())` |
| `TestDatabase.update(connection, sql, values...)` | `TestSql.client(dataSource).sql(sql).params(values...).update()` |
| `TestDatabase.prepare()`, `reset()`, `clearData()`, `dropManagedSchemas()`, `dropTables(...)` | Not needed: each lease is a database of its own. `TestDatabases.newEmptyDatabase()` gives one without tables |
| `TestDatabase.createNamedDatabase(...)` | `TestDatabases` makes the databases |
| `TestDatabase.renewConnections(pool)` | `Pools.renewConnections(pool)` |
| `TestDatabase.tables(connection)`, `managedSchemas()` | `SchemaMetadata` of `commons-migration` |
| `TestDatabase.firstRow()`, `lockedSelect(...)` | Removed: write the statement for the products the test runs on |
| `TestDatabase.POOL_SIZE`, `TestDatabaseExtension.POOL_SIZE`, `ACCOUNT_CONNECTION_LIMIT`, `RESERVED_CONNECTIONS` | Removed. `-P<prefix>.test.database.connections` sets the budget of the account |
| `@DatabaseTest.Fresh` | Removed: every test has a database of its own |
| `LockWaits` static methods | `LockWaits.observing(dataSource)` or `lease.lockWaits()`, then `awaitSoleWaiterBlockedBy(holder, limit)` or `awaitBlockedBy(holder, waiters, limit)`. `pause()` is gone |
| `ScarcePool.leaving(free)` | `lease.leaving(free)` |
| `Overlap.of(manager, dataSource, ...)`, `queuedFor(...)` | Also pass the `LockWaits` and a time limit. A first call that fails throws its own exception, and `queuedFor` refuses a lock statement that writes a row |
| `TestDatabaseProfile.keptTables`, `afterClear` | Gone. Each test gets a migrated database |
| `TestDatabaseProfile.dataSources(drivers, isolation, storage)`, `migrate(DataSourceFactory, config)` | `dataSources(isolation)`, `migrate(ConfiguredDataSources, config)` |

### Fixed

- File name checks refuse `CLOCK$`, a device name followed by a stream name, C1 controls and direction controls.
- Case and normalization are probed per folder.
- `commons-files` makes its loggers when they are used, and reports a draft that it cannot remove.
- A new key file of `LocalFileSealer` is forced to the device, and a first seal that loses the race for the name uses the key of the other writer.
- `HeaderTimeoutHttpClient` times only the headers, also on Java 26.
- JDBC URL checks accept an encoded `@` behind a port, find the Oracle password form behind leading blanks and no longer refuse a valid Db2 URL.
- MariaDB snapshot conflicts and the Oracle clock check.
- The migration runner keeps a dollar quoted string of PostgreSQL in one statement. Two runners that start together leave no failed attempt for a script that succeeded.
- `SET NOT NULL` on MariaDB and MySQL keeps the type, precision, `ON UPDATE`, comment, character set and collation of the column.
- SQL built for a product: a limited subquery without `ORDER BY` on SQL Server, `ORDER BY` after a parenthesis, the listing of PostgreSQL check constraints and escapes in MySQL expression defaults.
- `TlsStandIn` works in folders outside the code page.

### Security

- Signed jar checks in `commons-crypto` and `commons-gradle` refuse a jar that lacks a signed entry.
- Private storage and file access checks are stricter: the caller states who may use a file, and secret size is limited.
- Secret, storage key and canonical JSON inputs that have no exact byte form are refused, and shared JSON mapping refuses duplicate names.
- Transactions roll back on every exception.
- Database connections check more before use, and JDBC drivers can be pinned by digest.
- Passwords in JDBC URLs are detected and masked in more forms.
- Gradle tests no longer receive pipeline tokens.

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
