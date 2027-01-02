# Testing

**English** | [한국어](TESTING.ko.md) · [Documentation](README.md)

Run Docker Compose commands from the repository root and Gradle commands from inside `java/`. On Windows use `.\gradlew.bat` instead of `./gradlew`. When opening this repository in an IDE (such as IntelliJ IDEA), open or link `java/` as the Gradle project root.

## Tests that need no database server

```sh
cd java
./gradlew build
```

`build` runs the unit tests, which use the embedded H2 where they need a database. It leaves out the tests tagged `database` (configured via `DatabaseTestsPlugin` / the `databaseTests` extension) and the tests tagged `browser`.

### Browser tests

`-Pcommons.test.browser` also runs the tests tagged `browser`. The machine needs the browser.

### Random order, time zone and encoding

Test classes and methods run in a random order, so that a test that depends on another one fails in some run. Each run prints its seed at the start and after a failure. Run the same order again with `-Pcommons.test.seed=N`.

Test JVMs use the UTC time zone and UTF-8. They do not get `GITHUB_TOKEN`, `GH_TOKEN` or the Actions runtime tokens.

### Test dependency credentials

Running `cd java && ./gradlew build` or any test task resolves the test-only dependency `org.veridger:ledger-test-adapter` from GitHub Packages (this dependency is never included in published artifacts). Because GitHub Packages requires authentication even for public packages, configure one of the following before building:

- **GitHub Packages (`read:packages` classic token)**: add `githubUser` and `githubToken` (or `GitHubPackagesUsername` and `GitHubPackagesPassword`) to your user-level `~/.gradle/gradle.properties`, or set `GITHUB_ACTOR` and `GITHUB_TOKEN` environment variables. Never commit tokens to the repository.
- **Local Maven directory**: pass `-PveridgerLocalRepository=<dir>` pointing to a local Maven repository directory containing `org.veridger:ledger-test-adapter`.
- **Custom Maven repository**: register a repository for `org.veridger` via Gradle `--init-script`.

Without one of these configured, test classpath resolution fails immediately with instructions instead of an opaque Maven Central 404 error.

## Coverage

```sh
cd java
./gradlew test jacocoAggregateReport
```

`jacocoAggregateReport` (the `coverage-aggregate` plugin) adds up the coverage of all modules in `java/build/reports/jacoco/jacocoAggregateReport`, as XML and HTML. It starts no test: it reads the data of the test tasks that ran before it, so run `databaseTest` first to count the database tests too. `commons-e2e` is left out.

## Consumer builds

`./gradlew :commons-e2e:test` publishes every module to `java/commons-e2e/build/e2e-repository` and builds the programs in `commons-e2e/src/test/resources/consumer` from those artifacts alone. A new published module needs a consumer there.

## Supported database versions

| DBMS | Minimum Supported Version | Test Server (`dev/test-db/compose.yaml`) |
|---|---|---|
| PostgreSQL | 15+ | PostgreSQL 18 |
| Oracle | 12.2+ (Oracle 12.2 syntax contract; verified against 23ai Free + 12.2 grammar isolation tests) | Oracle Database 23ai Free |
| MySQL | 8.0+ | MySQL 8.4 LTS |
| MariaDB | 10.11 LTS+ | MariaDB 11.8 LTS |
| SQL Server | 2019+ (UTF-8 collation recommended; `CommonSql`/`DdlSyntax` normalize character operations to UTF-8 code points even on non-UTF-8 columns) | SQL Server 2022 |
| IBM Db2 (LUW) | 11.5+ | Db2 12.1 Community |
| H2 | 2.2+ | H2 2.x (Spring Boot BOM) |

## Database tests

The tests tagged `database` run in the `databaseTest` task, on one of seven database products: six database servers, and H2 in memory. The test servers are in [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml); Docker with Compose 2.30 or later is needed. They listen on `127.0.0.1` only, and the passwords in `dev/test-db/*.pw` are public test values.

### Start the test servers

PostgreSQL starts by default:

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
```

The other products are in the profile `dbms`. Start the ones you need by name, or all six:

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait mysql
docker compose -f dev/test-db/compose.yaml --profile dbms up -d --wait
```

The first start downloads the images. Oracle and Db2 take several minutes to become healthy. The Db2 container is privileged.

The accounts and grants are made once, on an empty data folder. After the scripts in `dev/test-db` have changed, remove the old servers with the command under [Clean up](#clean-up) and start them again.

### Run the tests

The property `commons.test.dbms` picks the product; without it the tests run on PostgreSQL. H2 runs inside the test JVM and needs no server. The build downloads the JDBC driver of that product. The defaults are in `java/gradle.properties`. Run the following from inside `java/`:

| Product | Command | Port |
|---|---|---|
| PostgreSQL 18 | `./gradlew databaseTest` | 55450 |
| Oracle Database 23ai Free | `./gradlew databaseTest -Pcommons.test.dbms=oracle` | 55451 |
| IBM Db2 (LUW) 12.1 Community | `./gradlew databaseTest -Pcommons.test.dbms=db2` | 55452 |
| SQL Server 2022 | `./gradlew databaseTest -Pcommons.test.dbms=sqlserver` | 55453 |
| MariaDB 11.8 LTS | `./gradlew databaseTest -Pcommons.test.dbms=mariadb` | 55454 |
| MySQL 8.4 LTS | `./gradlew databaseTest -Pcommons.test.dbms=mysql` | 55455 |
| H2 2.x | `./gradlew databaseTest -Pcommons.test.dbms=h2` | none |

A test that has nothing to check on a product is marked `@EnabledOnDatabase` or `@DisabledOnDatabase` with the reason, and is reported as disabled there. On H2 this includes the tests that watch a writer wait on a key another transaction has inserted and not committed: H2 retries such a statement instead of waiting on that transaction, so `LockWaits` and `Overlap` do not see the wait.

To use another database:

- Instead of the default PostgreSQL: give all three of `-Pcommons.test.database.url=<JDBC URL>`, `.user=<account>` and `.passwordFile=<file whose first line is the password>`. `-Pcommons.test.database.driverPath=<driver jar or folder>` names another driver.
- Instead of the server of a product: `-Pcommons.test.dbms=<product>` with `-Pcommons.test.dbms.url`, `.user`, `.passwordFile` or `.driverPath`.

Use an account and a database that hold nothing but test data: the tests drop and create what is in it. A server that does not answer fails the tests. They are never skipped.

### Database leases

Each test takes a `DatabaseLease` (`commons-test-database`): one database that only that test reads and writes.

- On PostgreSQL, with an account that may create databases (`CREATEDB`), a lease is a copy of a migrated template database, and tests run side by side.
- On MariaDB, MySQL and SQL Server a profile that returns `true` from `leasesNewDatabases()` gets a new database for each lease, if the account may make databases.
- On H2 (`jdbc:h2:mem:`) every lease is a new memory database, gone when the lease is closed. No password file or driver path is needed in the test settings.
- Otherwise the configured database is leased to one test at a time, also across JVMs, and is emptied and migrated again for each.
- `application()` is the pool of a less privileged account, when the settings name one (`.applicationUser`, `.applicationPasswordFile`). The PostgreSQL test server has such an account.
- The pools of a lease have auto-commit off, so a write without a commit is lost.
- `-Pcommons.test.database.connections=<number>` limits the connections that all leases of a test JVM hold.

### Clean up

```sh
docker compose -f dev/test-db/compose.yaml --profile dbms down -v
```

This removes the containers, the network and the anonymous volumes of this Compose project, and with them all test data.

## TypeScript package (`node/`)

Node.js 24 or later is needed, and a token with `read:packages` in your user `~/.npmrc` (`//npm.pkg.github.com/:_authToken=<token>`). Run inside `node/`:

```sh
npm ci
npm run lint
npm run typecheck
npm test
npm run e2e
```

`npm test` runs Vitest with files and tests in a random order; the seed is printed, and `COMMONS_TEST_SEED=<seed>` runs that order again. `npm run e2e` builds the package, packs it, installs the archive into the application in `node/e2e/consumer` and builds that application; it installs the other libraries from the public npm registry.

## Python package (`python/`)

Python 3.11 or later, Git and Bash are needed. Run inside `python/`:

```sh
python -m pip install --require-hashes -r requirements-dev.txt
python -B -m pytest
```

The tests run in a random order; the seed is printed, and `COMMONS_TEST_SEED=<seed>` runs that order again. They also cover the scripts of `shell/` and the workflows and actions of this root, and one test builds the wheel and installs it by its hash.

## Pull request checks

The workflow `.github/workflows/ci.yml` runs for pull requests to `develop` and `main`, and on request. It builds and tests on Ubuntu and Windows, including the browser tests, and runs `databaseTest` on each of the seven database products. It keeps the test reports as artifacts.

The workflow `.github/workflows/ci-node.yml` runs for the same events. On Ubuntu and Windows it lints, type checks and tests `node/` and runs `npm run e2e`.

The workflow `.github/workflows/ci-python.yml` runs for the same events. On Ubuntu and Windows, with Python 3.11 and 3.14, it tests `python/`.
