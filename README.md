# jaeseongs95-commons

General-purpose framework modules that any project can use. Every module is a plain Java 25 library on Spring Boot 4.1, works the same on Windows, Linux and macOS, and knows nothing about the projects that use it.

[한국어](README.ko.md)

## Modules

| Artifact | What it provides |
|---|---|
| `commons-base` | Secret values that never leak into logs, digests, timestamp conversion, frozen values, safe failure summaries |
| `commons-files` | Atomic file publication, owner-only files, portable paths, case and Unicode normalization probes, portable globs, file locks, sorted walks |
| `commons-crypto` | Sealing of stored secrets (AES-GCM with a key file), a private secret storage, segment encryption |
| `commons-process` | Running OS tools with deadlines and output limits, process trees, process identity, program lookup |
| `commons-json` | Jackson 3 mappers: shared, strict, canonical JSON with digest, immutable JSON |
| `commons-database` | SQL dialects of PostgreSQL, Oracle, MySQL, MariaDB, SQL Server, Db2 and H2 on Spring Data JDBC; statement assembly, connection setup, transactions, error translation, encrypted columns |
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

Pin an exact version; do not use `-SNAPSHOT` or version ranges. Build this repository with `./gradlew build` (JDK 25 is downloaded by Gradle if missing).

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
