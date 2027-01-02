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
    testImplementation("io.github.jaeseongs95.commons:commons-test-database:<version>")
}
```

## Gradle plugins (`commons-gradle`)

The plugin ids are `io.github.jaeseongs95.commons.<name>`. Take them from the same GitHub Packages repository, declared in `pluginManagement`, with the same credentials:

```kotlin
// settings.gradle.kts of a consuming project
pluginManagement {
    repositories {
        maven {
            name = "jaeseongs95Commons"
            url = uri("https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons")
            credentials(PasswordCredentials::class)
        }
        gradlePluginPortal()
    }
}
```

```kotlin
// build.gradle.kts of a module
plugins {
    `java-library`
    id("io.github.jaeseongs95.commons.java-conventions") version "<version>"
}
```

`<prefix>` is the Gradle property `commons.propertyPrefix` of your build, `commons` by default.

| Plugin | What it does | Settings |
|---|---|---|
| `java-conventions` | Toolchain, BOMs, compiler options and test JVM settings. Applies `heap-ledger`, `requested-poms`, `test-isolation`, `coverage` and `compiler-checks` | `<prefix>.java.*`, `<prefix>.test.timeZone`, `<prefix>.test.seed`, `<prefix>.test.concurrentClasses` |
| `test-conventions` | The test settings alone, for a build that configures Java itself: JUnit platform, random order, time zone, encoding, test summary | `testSuites` extension, `<prefix>.test.*` |
| `test-isolation` | Own home and temporary folders for each `Test` task, no pipeline tokens, no cached results | `testSuites` extension, `<prefix>.test.withheldEnvironment` |
| `compiler-checks` | `checkManagedVersions` and `checkCompilerWarnings` in `check` | |
| `coverage` | JaCoCo data of a module, shared with other modules' reports | `<prefix>.coverage.modules`, `<prefix>.coverage.excludedModules` |
| `coverage-aggregate` | `jacocoAggregateReport`, one report of the coverage of all modules. It starts no test | `<prefix>.coverage.modules`, `<prefix>.coverage.excludedModules`, `coverageAggregate.executionData` |
| `test-time-summary` | `testTimeSummary` writes `build/reports/test-times/summary.txt` | |
| `third-party-notices` | `checkThirdPartyNotices` in `check` | `<prefix>.notices.license`, `.file`, `.ownGroups` |
| `trusted-artifacts` | `verifyTrustedArtifactsOffClasspath` in `check`; needs `gradle/verification-metadata.xml` | |
| `runtime-classpath` | `verifyRuntimeClasspath` in `check` | `<prefix>.runtimeClasspath.forbidden`, `.allowed`, `.forbiddenProjects` |
| `requested-poms` | `verifyRequestedPoms` in `check` | |
| `heap-ledger`, `heap-ledger-guard` | One memory limit for the builds of a machine. Off by default | `<prefix>.heap.ledger`, `<prefix>.build.heapLimitMiB` |
| `database-tests` | `test` and `databaseTest` tasks; see `databaseTests` extension | `<prefix>.test.database.*`, `<prefix>.test.dbms.*` |
| `mutation-testing` | PIT, only for a run that asks for `pitest` or passes `-Ppitest=true`. Add `id("info.solidsoft.pitest") version "..." apply false` yourself | `mutationTesting` extension, `<prefix>.pitest.classes`, `<prefix>.pitest.excludedTags` |
| `script-assembly` | `assembleScripts` runs every `AssembleScriptTask` of the build, which writes sh and cmd installers from a template and shared fragments. Not part of `build` or `check` | `AssembleScriptTask` properties |

`testSuites.suite("integrationTest")` adds a suite with its source set `src/integrationTest` and its task in `check`. `testSuites.split("test", "slowTest", "slow") { }` runs the tests tagged `slow` of the suite `test` in a task of their own; `alone()` in its block keeps that task from running beside others. `-P<prefix>.test.forks` sets the number of test JVMs of a task.

## Building and testing

Run Gradle commands from inside `java/` (in IntelliJ IDEA or other IDEs, open or link `java/` as the Gradle project root):

```sh
cd java
./gradlew build
./gradlew test jacocoAggregateReport
```

Start the shared test databases from the repository root before running `databaseTest`:

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
cd java && ./gradlew databaseTest
```

Tests run in a random order; the seed is printed and `-Pcommons.test.seed=N` runs that order again. Browser tests run only with `-Pcommons.test.browser`.

See [docs/TESTING.md](../docs/TESTING.md) for all six DBMS servers and [docs/RELEASING.md](../docs/RELEASING.md) for releasing Java artifacts (`.github/workflows/publish-java.yml`).

## Layout

- `settings.gradle.kts` — module list (26 published modules + `commons-e2e`)
- `build.gradle.kts` — combined JaCoCo report (`jacocoAggregateReport`, plugin `coverage-aggregate`)
- `gradle.properties` — shared Java SemVer `version` and `group`
- `gradle/libs.versions.toml` — dependency versions outside the Spring Boot BOM
- `build-logic/` — convention plugin `io.github.jaeseongs95.commons.library`
- `lombok.config` — compile-only Lombok settings
