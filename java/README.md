# jaeseongs95-commons (Java)

**English** | [한국어](README.ko.md) · [Repository Root](../README.md)

Independent Java 25 / Gradle 9.9.4 / Spring Boot 4.1.4 root of `jaeseongs95-commons`. Maven coordinates (`io.github.jaeseongs95.commons:commons-<area>:<version>`) and Java package names remain unchanged.

## Prerequisites

- JDK 25 (Gradle toolchain downloads it if missing)
- Docker with Compose 2.30+ (only for `databaseTest`)
- GitHub Packages `read:packages` credentials (or `-PveridgerLocalRepository=<dir>` / `--init-script`) for the test-only `org.veridger:ledger-test-adapter` dependency; see [docs/TESTING.md](../docs/TESTING.md)

## Quick start (consuming)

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

## Building and testing

Run Gradle commands from inside `java/` (in IntelliJ IDEA or other IDEs, open or link `java/` as the Gradle project root):

```sh
cd java
./gradlew build
./gradlew testCodeCoverageReport
```

Start the shared test databases from the repository root before running `databaseTest`:

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
cd java && ./gradlew databaseTest
```

See [docs/TESTING.md](../docs/TESTING.md) for all six DBMS servers and [docs/RELEASING.md](../docs/RELEASING.md) for releasing Java artifacts (`.github/workflows/publish-java.yml`).

## Layout

- `settings.gradle.kts` — module list (11 published modules + `commons-e2e`)
- `build.gradle.kts` — combined JaCoCo report (`testCodeCoverageReport`)
- `gradle.properties` — shared Java SemVer `version` and `group`
- `gradle/libs.versions.toml` — dependency versions outside the Spring Boot BOM
- `build-logic/` — convention plugin `io.github.jaeseongs95.commons.library`
- `lombok.config` — compile-only Lombok settings
