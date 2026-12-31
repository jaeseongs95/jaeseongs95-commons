# jaeseongs95-commons

General-purpose framework modules that any project can use. Every module is a Java 25 library on Spring Boot 4.1 (future language ecosystems can follow the same contracts), works the same on Windows, Linux and macOS, and knows nothing about the projects that use it.

[**한국어**](README.ko.md)

## Modules

| Artifact | What it provides |
|---|---|
| `commons-base` | Secret values that never leak into logs, digests, timestamp conversion, frozen values, safe failure summaries |
| `commons-files` | Atomic file publication, owner-only files, portable paths, case and Unicode normalization probes, portable globs, file locks, sorted walks |
| `commons-crypto` | Sealing of stored secrets (AES-GCM with a key file), a private secret storage, segment encryption |
| `commons-process` | Running OS tools with deadlines and output limits, process trees, process identity, program lookup |
| `commons-json` | Jackson 3 mappers: shared, strict, canonical JSON with digest, immutable JSON |
| `commons-database` | SQL dialects and `SqlTarget` abstraction for PostgreSQL, Oracle, MySQL, MariaDB, SQL Server, Db2 and H2 on Spring Data JDBC; closed ANSI SQL compiler (`CommonSql`), cross-DBMS index DDL, statement assembly, connection setup, transactions, error translation, encrypted columns |
| `commons-migration` | History-based migration of SQL scripts translated to the connected product's dialect |
| `commons-spring` | UTC timestamp converters, insert-only repository fragments, guarded writes, catalog message sources, validation constraints |
| `commons-server` | Server entrance building blocks: attempt limits, stateless challenges, Ed25519 keys, JWT decoding, security headers, body limits, signed jar checks, loopback binding |
| `commons-test` | JUnit test support: child JVMs, file system features, links, Git fixtures, TLS stand-ins, real test databases |
| `commons-gradle` | Gradle plugins: Java conventions, coverage, test suites, machine-wide heap ledger, mutation testing, compiler warning and managed version checks, jar signing, database test lanes |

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
}
```

Pin an exact version; do not use `-SNAPSHOT` or version ranges. Build this repository from source with `./gradlew build` (JDK 25 is downloaded by Gradle if missing). Running tests resolves the test-only `org.veridger:ledger-test-adapter` dependency from GitHub Packages, so configure a `read:packages` token (`githubUser`/`githubToken` or `GitHubPackagesUsername`/`GitHubPackagesPassword` in your user `gradle.properties`, or `GITHUB_ACTOR`/`GITHUB_TOKEN` environment variables), pass `-PveridgerLocalRepository=<dir>`, or provide a custom repository via `--init-script`; see [docs/TESTING.md](docs/TESTING.md).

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

- **`SqlTarget` extensibility**: `SqlTarget` (`dialect()`, `columnTypes()`, `ddl()`) lets future database targets integrate with the query compiler (`CommonSql`), index DDL (`DdlSyntax`), `SchemaMetadata(Connection, String, DdlSyntax)` / `forCurrentSchema(Connection, DdlSyntax)`, and conformance tests without modifying compiler or emitter core code. Built-in connection auto-detection and `HistoryMigrator` remain backed by `DatabaseProduct`.
- **Closed ANSI SQL compiler**: `CommonSql.compile` / `ConnectedDialect.compile` (`CompiledQuery`) accepts a closed ANSI SQL subset and excludes vendor-specific functions, hints, and syntax. Non-ANSI transformations belong in the application layer (Java).
- **Cross-DBMS index DDL**: `DdlSyntax` provides `IndexDefinition`, `IndexColumn`, `SortDirection`, `IndexRef`, `createIndex`, and `dropIndex(IndexRef)`. `UNIQUE` indexes are contracted for `NOT NULL` columns only.
- **Character-unit contract**: `OCTET_LENGTH` guarantees identical UTF-8 byte lengths across all 7 engines for non-LOB character expressions (`CLOB`/`longTextType` excluded — use `Utf8Size`), including non-UTF-8 SQL Server collations. `SUBSTRING`/`POSITION` match across all 7 engines for BMP characters. For supplementary characters (such as emoji), all 6 server engines count Unicode code points across `textType(...)`, `personTextType(...)`, literals, and bound `:named` parameters, while H2 counts UTF-16 code units, so slice or locate supplementary characters in Java using `String.codePoints()` when targeting H2 as well.

## Documentation

See [docs/README.md](docs/README.md) for testing ([docs/TESTING.md](docs/TESTING.md)) and release procedures ([docs/RELEASING.md](docs/RELEASING.md)).

## Versioning

All modules share one version and follow [Semantic Versioning](https://semver.org/). See [docs/RELEASING.md](docs/RELEASING.md).

## Security

To report a security vulnerability privately, see [SECURITY.md](SECURITY.md).

## Contributions

This repository does not accept outside contributions. Bug reports are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[Apache License 2.0](LICENSE)
