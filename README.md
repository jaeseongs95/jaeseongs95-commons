# jaeseongs95-commons

General-purpose framework modules organized as independent language roots. Every module works the same on Windows, Linux and macOS, and knows nothing about the projects that use it.

**English** | [한국어](README.ko.md)

## Languages

| Directory | Ecosystem | Status | Guide |
|---|---|---|---|
| [`java/`](java/) | Java 25 / Spring Boot 4.1 (Gradle 9.9.4) | Active | [java/README.md](java/README.md) |
| [`node/`](node/) | TypeScript (React 19, Inertia 3), npm package `@jaeseongs95/commons-web` | Active | [node/README.md](node/README.md) |
| [`python/`](python/) | Python 3.11+, package `jaeseongs95-commons-repo` (with the scripts of [`shell/`](shell/)) | Active | [python/README.md](python/README.md) |

Each language root owns its build, test, and publish configuration. The repository root holds shared rules, license, documentation, and the shared test database setup ([`dev/test-db/`](dev/test-db/)).

## Java modules (`java/`)

There are 26 published modules. Maven coordinates (`io.github.jaeseongs95.commons:commons-<area>:<version>`) and Java package names remain unchanged under `java/`.

| Artifact | What it provides |
|---|---|
| `commons-base` | Secret values that never leak into logs, digests, canonical JSON text, timestamps, frozen values, release versions, visible text, web addresses, JDBC URL passwords, safe failure summaries |
| `commons-files` | Atomic file publication, owner-only files and access policies, path guards, portable paths and globs, case and Unicode normalization probes, file locks, sorted walks |
| `commons-secure-files` | Owner-only and shared files and folders, pinned folders, access lists, private temporary folders |
| `commons-segment-store` | An append-only store of encrypted files |
| `commons-crypto` | Sealing of stored secrets (AES-GCM with a key file), a private secret storage, segment encryption, Ed25519 and compact JWS, SSH signature and signed jar checks |
| `commons-process` | Running OS tools with deadlines and output limits, process trees, process identity, program lookup |
| `commons-json` | Jackson 3 mappers: shared, strict, canonical JSON with digest, immutable JSON |
| `commons-http` | One deadline per exchange, bounded downloads, pinned GET requests, public address checks |
| `commons-oauth` | Sign-in with PKCE, a token cache, remote keys and token verification outside a servlet container |
| `commons-mcp` | MCP over Streamable HTTP: server transport, tool schemas, argument binding and the parts of a client |
| `commons-cli` | A frame for command line programs: commands, options, messages and exit codes |
| `commons-resident` | A program that stays running for one user: single instance, local connection, installed copies, start at sign-in |
| `commons-install` | Installing a service on Windows and Linux: service definitions, managed files, backups, AOT caches and health checks |
| `commons-database` | SQL dialects and `SqlTarget` abstraction for PostgreSQL, Oracle, MySQL, MariaDB, SQL Server, Db2 and H2 on Spring Data JDBC; closed ANSI SQL compiler (`CommonSql`), cross-DBMS index DDL, statement assembly, checked connections, pinned drivers, transactions, concurrent writes, error translation, encrypted columns |
| `commons-migration` | History-based migration of SQL scripts translated to the connected product's dialect |
| `commons-spring` | Catalog message sources, validation constraints, settings file loaders, random generator beans, resources by accepted encoding |
| `commons-spring-database` | UTC timestamp converters, insert-only repository fragments, guarded writes, column type overrides |
| `commons-server` | Server entrance building blocks: attempt limits, delay budgets, stateless challenges, sealed tickets, JWT decoding, security headers, body limits, loopback binding, OAuth2 sign-in cookies |
| `commons-test` | JUnit test support: child JVMs and processes, in-memory and faulty file systems, links, Git fixtures, TLS, HTTP and OIDC stand-ins, software passkeys, log capture |
| `commons-test-database` | A database of its own for each test, lock waits, overlapping transactions |
| `commons-test-browser` | Headless Chrome, Chromium, Edge and Firefox |
| `commons-test-rules` | ArchUnit and source rules |
| `commons-test-spring` | Test tools for servlets and Spring applications |
| `commons-test-report` | Reading JUnit XML and coverage reports, and merging the results of a case |
| `commons-java-source` | Reading Java source without compiling it: declarations and tests |
| `commons-gradle` | Gradle plugins: Java conventions, test suites, compiler checks, test isolation, coverage of one and of all modules, test time summary, third-party notices, trust rules, run time class path, heap ledger, mutation testing, jar signing, database test lanes |

## Quick start

The modules are published to GitHub Packages, which asks for a login even for public packages (a token with `read:packages`):

```kotlin
// settings.gradle.kts of a consuming project
dependencyResolutionManagement {
    repositories {
        maven {
            name = "jaeseongs95Commons"
            url = uri("https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons")
            credentials(PasswordCredentials::class) // properties jaeseongs95CommonsUsername, jaeseongs95CommonsPassword
            content { includeGroup("io.github.jaeseongs95.commons") }
        }
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts of a consuming project
dependencies {
    implementation("io.github.jaeseongs95.commons:commons-database:<version>")
    testImplementation("io.github.jaeseongs95.commons:commons-test:<version>")
    testImplementation("io.github.jaeseongs95.commons:commons-test-database:<version>")
}
```

Pin an exact version; do not use `-SNAPSHOT` or version ranges. Build the Java modules from source inside `java/` (JDK 25 is downloaded by Gradle if missing):

```sh
cd java
./gradlew build
```

Running tests resolves the test-only `org.veridger:ledger-test-adapter` dependency from GitHub Packages, so configure a `read:packages` token (`githubUser`/`githubToken` or `GitHubPackagesUsername`/`GitHubPackagesPassword` in your user `gradle.properties`, or `GITHUB_ACTOR`/`GITHUB_TOKEN` environment variables), pass `-PveridgerLocalRepository=<dir>`, or provide a custom repository via `--init-script`; see [docs/TESTING.md](docs/TESTING.md).

## TypeScript package (`node/`)

`@jaeseongs95/commons-web` holds screen parts for React and Inertia applications. It is published to GitHub Packages, which asks for a login even for public packages (a token with `read:packages` in your user `~/.npmrc`). Put `@jaeseongs95:registry=https://npm.pkg.github.com` in the `.npmrc` of the project, then `npm install --save-exact @jaeseongs95/commons-web`. See [node/README.md](node/README.md) for the entries and the build and test commands.

## Supported databases

| DBMS | Minimum Supported Version | Test Server (`dev/test-db/compose.yaml`) |
|---|---|---|
| PostgreSQL | 15+ | PostgreSQL 18 |
| Oracle | 12.2+ (Oracle 12.2 syntax contract; verified against 23ai Free + 12.2 grammar isolation tests) | Oracle Database 23ai Free |
| MySQL | 8.0+ | MySQL 8.4 LTS |
| MariaDB | 10.11 LTS+ | MariaDB 11.8 LTS |
| SQL Server | 2019+ (UTF-8 collation recommended; `CommonSql`/`DdlSyntax` normalize character operations to UTF-8 code points even on non-UTF-8 columns) | SQL Server 2022 |
| IBM Db2 (LUW) | 11.5+ | Db2 12.1 Community |
| H2 | 2.2+ | H2 2.x (Spring Boot BOM) |

Key `commons-database` contracts:

- **`SqlTarget` extensibility**: `SqlTarget` (`dialect()`, `columnTypes()`, `ddl()`, `overrideKey()`) lets future database targets integrate with the query compiler (`CommonSql`), index DDL (`DdlSyntax`), `SchemaMetadata(Connection, String, DdlSyntax)` / `forCurrentSchema(Connection, DdlSyntax)`, `HistoryMigrator` (`MigrationOptions.withTarget` and `ConfiguredColumnTypes`), and conformance tests without modifying compiler or emitter core code. Built-in connection auto-detection remains backed by `DatabaseProduct`.
- **Closed ANSI SQL compiler**: `CommonSql.compile` / `ConnectedDialect.compile` (`CompiledQuery`) accepts a closed ANSI SQL subset (including ANSI `DATE 'YYYY-MM-DD'` literals and `CAST` to `SMALLINT`, `INTEGER`, `DECIMAL(p, s)`, `BIGINT`, `VARCHAR(n)`, `DATE`, `TIMESTAMP`) and excludes vendor-specific functions, hints, and syntax. Non-ANSI transformations belong in the application layer (Java).
- **Cross-DBMS index DDL**: `DdlSyntax` provides `IndexDefinition`, `IndexColumn`, `SortDirection`, `IndexRef`, `createIndex`, and `dropIndex(IndexRef)`. `UNIQUE` indexes are contracted for `NOT NULL` columns only.
- **Character-unit contract**: `OCTET_LENGTH` guarantees identical UTF-8 byte lengths across all 7 engines for non-LOB character expressions (`CLOB`/`clobType` excluded — use `Utf8Size`), including non-UTF-8 SQL Server collations. `SUBSTRING`/`POSITION` match across all 7 engines for BMP characters. For supplementary characters (such as emoji), all 6 server engines count Unicode code points across `varcharType(...)`, `nvarcharType(...)`, literals, and bound `:named` parameters, while H2 counts UTF-16 code units, so slice or locate supplementary characters in Java using `String.codePoints()` when targeting H2 as well.
- **Transactions and multi-datasource wiring**: `DatabaseTransactionConfiguration` registers `transactionManager`, `databaseJdbcClient`, `databaseErrorTranslationAdvisor` (optional `AdvisedPackages`, defaulting to `AdvisedPackages.EMPTY`), and `databaseTransactionBinding` over the primary `DataSource` without forcing `proxyTargetClass`. Every exception rolls a transaction back, checked exceptions too. Applications with multiple data sources can wire each one directly through `DatabaseTransactionSupport` static factories.

### Standard column types and physical limits

`ColumnTypes` defines thirteen portable SQL types (plus `booleanLiteral` and `identityClause`). `TIME` is intentionally excluded because Oracle 12.2+ has no native SQL `TIME` data type. The framework validates only structural bounds (`length >= 1`, `precision >= 1`, `0 <= scale <= precision`); physical engine limits are enforced by the target DBMS or caller overrides.

| Method | PostgreSQL 15+ | Oracle 12.2+ | MySQL 8.0+ | MariaDB 10.11+ | SQL Server 2019+ | IBM Db2 11.5+ | H2 2.2+ |
|---|---|---|---|---|---|---|---|
| `booleanType()` | `BOOLEAN` | `NUMBER(1)` | `BOOLEAN` | `BOOLEAN` | `BIT` | `BOOLEAN` | `BOOLEAN` |
| `smallintType()` | `SMALLINT` | `NUMBER(5)` | `SMALLINT` | `SMALLINT` | `SMALLINT` | `SMALLINT` | `SMALLINT` |
| `integerType()` | `INTEGER` | `NUMBER(10)` | `INTEGER` | `INTEGER` | `INT` | `INTEGER` | `INTEGER` |
| `bigintType()` | `BIGINT` | `NUMBER(19)` | `BIGINT` | `BIGINT` | `BIGINT` | `BIGINT` | `BIGINT` |
| `decimalType(p, s)` | `DECIMAL(p, s)` (p: 1..1,000; unparameterized `NUMERIC`: 131,072 int digits) | `NUMBER(p, s)` (p: 1..38) | `DECIMAL(p, s)` (p: 1..65, s: 0..30) | `DECIMAL(p, s)` (p: 1..65, s: 0..38) | `DECIMAL(p, s)` (p: 1..38) | `DECIMAL(p, s)` (p: 1..31) | `DECIMAL(p, s)` (p: up to 100,000) |
| `charType(n)` | `CHAR(n)` (10,485,760 chars) | `CHAR(n CHAR)` (2,000 bytes) | `CHAR(n)` (255 chars) | `CHAR(n)` (255 chars) | `CHAR(n)` (8,000 bytes) | `CHAR(n)` (255 OCTETS) | `CHAR(n)` (UTF-16) |
| `varcharType(n)` | `VARCHAR(n)` (10,485,760 chars) | `VARCHAR2(n CHAR)` (4,000 bytes; 32,767 EXTENDED) | `VARCHAR(n)` (65,535B row; ~16,383 `utf8mb4`) | `VARCHAR(n)` (65,535B row; ~16,383 `utf8mb4`) | `VARCHAR(n)` (8,000 bytes) | `VARCHAR(n CODEUNITS32)` (8,168) | `VARCHAR(n)` (UTF-16) |
| `nvarcharType(n)` | `VARCHAR(n)` | `VARCHAR2(n CHAR)` | `VARCHAR(n)` (`utf8mb4`) | `VARCHAR(n)` (`utf8mb4`) | `NVARCHAR(n)` (4,000 UTF-16) | `VARCHAR(n CODEUNITS32)` (8,168) | `VARCHAR(n)` (UTF-16) |
| `clobType()` | `TEXT` (~1 GB) | `CLOB` | `LONGTEXT` (~4 GB) | `LONGTEXT` (~4 GB) | `NVARCHAR(MAX)` (~2 GB) | `CLOB(2147483647)` | `CHARACTER LARGE OBJECT(2147483647)` |
| `dateType()` | `DATE` | `DATE` (includes time) | `DATE` (1000..9999) | `DATE` (1000..9999) | `DATE` (0001..9999) | `DATE` | `DATE` |
| `timestampType()` | `TIMESTAMP` | `TIMESTAMP` | `DATETIME(3)` (1000..9999) | `DATETIME(3)` (1000..9999) | `DATETIME2(3)` | `TIMESTAMP` | `TIMESTAMP` |
| `varbinaryType(n)` | `BYTEA` (~1 GB) | `RAW(n)` (2,000 bytes; 32,767 EXTENDED) | `VARBINARY(n)` (65,535B row) | `VARBINARY(n)` (65,535B row) | `VARBINARY(n)` (8,000 bytes) | `VARBINARY(n)` (32,672 bytes) | `VARBINARY(n)` |
| `blobType()` | `BYTEA` (~1 GB) | `BLOB` | `LONGBLOB` (~4 GB) | `LONGBLOB` (~4 GB) | `VARBINARY(MAX)` (~2 GB) | `BLOB(2147483647)` | `BINARY LARGE OBJECT(2147483647)` |

### YAML column type overrides (`commons-spring-database`)

With `commons-spring-database` on the classpath, `CommonsDatabaseTypesAutoConfiguration` binds `commons.database.types.*` into a validated `ColumnTypeOverrides` bean (product entries override `defaults`, which override built-in mappings):

```yaml
commons:
  database:
    types:
      defaults:
        decimal: "NUMERIC({precision}, {scale})"
      products:
        postgresql:
          varchar: "CHARACTER VARYING({length})"
          clob: "TEXT"
```

Templates are validated fail-fast against a strict SQL type grammar allowlist (`ColumnTypeTemplates`), rejecting invalid keywords, punctuation, comments, and unsupported placeholders without echoing rejected input.

## Documentation

See [docs/README.md](docs/README.md) for the Java guide ([java/README.md](java/README.md)), the TypeScript package ([node/README.md](node/README.md)), the Python tools ([python/README.md](python/README.md)), testing ([docs/TESTING.md](docs/TESTING.md)), release procedures ([docs/RELEASING.md](docs/RELEASING.md)), and adding a new language ([docs/ADDING_A_LANGUAGE.md](docs/ADDING_A_LANGUAGE.md)).

## Versioning

Each language root carries one shared version for its modules and follows [Semantic Versioning](https://semver.org/). See [docs/RELEASING.md](docs/RELEASING.md).

## Security

To report a security vulnerability privately, see [SECURITY.md](SECURITY.md).

## Contributions

This repository does not accept outside contributions. Bug reports are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[Apache License 2.0](LICENSE)
