# Releasing

**English** | [한국어](RELEASING.ko.md) · [Documentation](README.md)

Each language root of this repository releases its modules **together under one version**. Java uses `java/gradle.properties` and tag `vX.Y.Z`; future language roots use their own version manifest, workflow (`.github/workflows/publish-<lang>.yml`), and prefixed tag (`<lang>-vX.Y.Z`). Versions follow [Semantic Versioning 2.0.0](https://semver.org/).

## Choosing the version

| What changed | Bump (from 1.0.0) | Bump (while 0.y.z) |
|---|---|---|
| A change that breaks the public API (removal, renamed or changed signature, changed behavioral promise) | MAJOR | y |
| A compatible addition | MINOR | y or z |
| Bug fixes only | PATCH | z |

The public API is every `public` type of a module and its `public` and `protected` members. A package whose name contains `internal` is not public API.

## Before releasing (Java)

1. `main` is clean and `cd java && ./gradlew build` passes (all tests included).
2. If a module that touches a database changed, its tests passed on the test database of every supported DBMS.
3. Known vulnerabilities (CVEs) and licenses of the dependencies were checked.
4. If the public API changed, `CHANGELOG.md` and `CHANGELOG.ko.md` state what breaks and how to migrate.

## Releasing Java

The branching model is GitFlow (`AGENTS.md`, "가지 전략").

1. Branch `release/<version>` off `develop`.
2. On it, drop `-SNAPSHOT` from `version` in `java/gradle.properties` and turn the `Unreleased` section of `CHANGELOG.md` and `CHANGELOG.ko.md` into a section for that version with its date ([Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/)). Commit `chore(release): v<version>`.
3. Merge `release/<version>` into `main` through a pull request (merge commit).
4. Tag that merge commit on `main` `v<version>` and publish a GitHub Release from the tag with the changelog entry. The workflow `.github/workflows/publish-java.yml` checks the tag and version, runs `./gradlew --no-daemon build publishAllPublicationsToStagingRepository` in `java/`, stages the verified publications, and uploads them to **GitHub Packages** in a separate publish job. Each module appears under the repository's Packages.
5. Merge `release/<version>` into `develop` as well and raise `version` in `java/gradle.properties` on `develop` to the next `-SNAPSHOT`.

A published version cannot be published again. If the workflow fails, fix the cause and release the next PATCH version. To try a build locally, run `./gradlew publishToMavenLocal` inside `java/` to publish to `~/.m2` only.

To add a release workflow for a new language root, see [ADDING_A_LANGUAGE.md](ADDING_A_LANGUAGE.md).

## Consuming a release

GitHub Packages requires authentication even for public packages: use your user name and a token with `read:packages`, or `GITHUB_TOKEN` in GitHub Actions.

```kotlin
// settings.gradle.kts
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

Each consuming project pins an **exact version** in its version catalog. Do not use `-SNAPSHOT` or ranges (`+`, `[1.0,2.0)`). Run the project's full test suite when taking a new version.
