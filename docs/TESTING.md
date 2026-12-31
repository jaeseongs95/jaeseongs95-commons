# Testing

**English** | [한국어](TESTING.ko.md) · [Documentation](README.md)

Run Docker Compose commands from the repository root and Gradle commands from inside `java/`. On Windows use `.\gradlew.bat` instead of `./gradlew`. When opening this repository in an IDE (such as IntelliJ IDEA), open or link `java/` as the Gradle project root.

## Tests that need no database server

```sh
cd java
./gradlew build
```

`build` runs the unit tests, which use the embedded H2 where they need a database. It leaves out the tests tagged `database` (configured via `DatabaseTestsPlugin` / the `databaseTests` extension).

### Test dependency credentials

Running `cd java && ./gradlew build` or any test task resolves the test-only dependency `org.veridger:ledger-test-adapter` from GitHub Packages (this dependency is never included in published artifacts). Because GitHub Packages requires authentication even for public packages, configure one of the following before building:

- **GitHub Packages (`read:packages` classic token)**: add `githubUser` and `githubToken` (or `GitHubPackagesUsername` and `GitHubPackagesPassword`) to your user-level `~/.gradle/gradle.properties`, or set `GITHUB_ACTOR` and `GITHUB_TOKEN` environment variables. Never commit tokens to the repository.
- **Local Maven directory**: pass `-PveridgerLocalRepository=<dir>` pointing to a local Maven repository directory containing `org.veridger:ledger-test-adapter`.
- **Custom Maven repository**: register a repository for `org.veridger` via Gradle `--init-script`.

Without one of these configured, test classpath resolution fails immediately with instructions instead of an opaque Maven Central 404 error.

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

The tests tagged `database` run in the `databaseTest` task, on one of six database products. The test servers are in [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml); Docker with Compose 2.30 or later is needed. They listen on `127.0.0.1` only, and the passwords in `dev/test-db/*.pw` are public test values.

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

### Run the tests

The property `commons.test.db.product` picks the server; without it the tests run on PostgreSQL. The build downloads the JDBC driver of that product. Run the following from inside `java/`:

| Product | Command | Port |
|---|---|---|
| PostgreSQL 18 | `./gradlew databaseTest` | 55450 |
| Oracle Database 23ai Free | `./gradlew databaseTest -Pcommons.test.db.product=oracle` | 55451 |
| IBM Db2 (LUW) 12.1 Community | `./gradlew databaseTest -Pcommons.test.db.product=db2` | 55452 |
| SQL Server 2022 | `./gradlew databaseTest -Pcommons.test.db.product=sqlserver` | 55453 |
| MariaDB 11.8 LTS | `./gradlew databaseTest -Pcommons.test.db.product=mariadb` | 55454 |
| MySQL 8.4 LTS | `./gradlew databaseTest -Pcommons.test.db.product=mysql` | 55455 |

Run one `databaseTest` at a time on one server: the tests drop and create what is in its database.

To use another server or driver, give the settings that differ: `-Pcommons.test.db.url=<JDBC URL>`, `-Pcommons.test.db.user=<account>`, `-Pcommons.test.db.passwordFile=<file whose first line is the password>`, `-Pcommons.test.db.driverPath=<driver jar or folder>`. Use an account and a database that hold nothing but test data.

A server that does not answer fails the tests. They are never skipped.

### Clean up

```sh
docker compose -f dev/test-db/compose.yaml --profile dbms down -v
```

This removes the containers, the network and the anonymous volumes of this Compose project, and with them all test data.
