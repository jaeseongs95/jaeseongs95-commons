# Releasing

**English** | [한국어](RELEASING.ko.md) · [Documentation](README.md)

Each language root of this repository releases its modules **together under one version**. Java uses `java/gradle.properties` and tag `vX.Y.Z`, Node uses `node/package.json` and tag `node-vX.Y.Z`; every other language root uses its own version manifest, workflow (`.github/workflows/publish-<lang>.yml`), and prefixed tag (`<lang>-vX.Y.Z`). Versions follow [Semantic Versioning 2.0.0](https://semver.org/).

## Choosing the version

| What changed | Bump (from 1.0.0) | Bump (while 0.y.z) |
|---|---|---|
| A change that breaks the public API (removal, renamed or changed signature, changed behavioral promise) | MAJOR | y |
| A compatible addition | MINOR | y or z |
| Bug fixes only | PATCH | z |

The public API is every `public` type of a module and its `public` and `protected` members. A package whose name contains `internal` is not public API.

## Before releasing (Java)

1. `main` is clean and the pull request checks (`.github/workflows/ci.yml`) pass on the release pull request.
2. The database tests passed on every supported DBMS (the `database` jobs of those checks).
3. Known vulnerabilities (CVEs) and licenses of the dependencies were checked.
4. If the public API changed, `CHANGELOG.md` and `CHANGELOG.ko.md` state what breaks and how to migrate.

## Releasing Java

The branching model is GitFlow (`AGENTS.md`, "가지 전략").

1. Branch `release/<version>` off `develop`.
2. On it, drop `-SNAPSHOT` from `version` in `java/gradle.properties` and turn the `Unreleased` section of `CHANGELOG.md` and `CHANGELOG.ko.md` into a section for that version with its date ([Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/)). Commit `chore(release): v<version>`.
3. Merge `release/<version>` into `main` through a pull request (merge commit).
4. Tag that merge commit on `main` `v<version>` and publish a GitHub Release from the tag with the changelog entry. Do not mark it as a prerelease: the workflow does not run for one. The workflow `.github/workflows/publish-java.yml` checks the tag and version, verifies the tag commit with `ci.yml`, builds the publications in `java/` (`publishAllPublicationsToStagingRepository`), and a separate job checks them and uploads them to **GitHub Packages**. Each module appears under the repository's Packages.
5. Merge `release/<version>` into `develop` as well and raise `version` in `java/gradle.properties` on `develop` to the next `-SNAPSHOT`.

If the upload stops half way, **re-run the failed jobs** within 30 days. A file that is already published with the same content is left as it is, and a file with other content stops the run. The POM and module files go last, so a version is not complete before them. Do not use **Re-run all jobs**: it rebuilds the artifacts, and different bytes stop the run.

A published file is never replaced. If the cause needs a change in the code, release the next PATCH version. To try a build locally, run `./gradlew publishToMavenLocal` inside `java/` to publish to `~/.m2` only.

## Releasing Node

The version is `version` of `node/package.json` (with the same number in `node/package-lock.json`; `npm version <version> --no-git-tag-version` inside `node/` writes both). Take the same branching steps as for Java, then tag the merge commit on `main` `node-v<version>` and publish a GitHub Release from that tag, not marked as a prerelease. The workflow `.github/workflows/publish-node.yml` checks the tag and the version, verifies the tag commit with `ci-node.yml`, packs the package in one job, and uploads that archive to GitHub Packages in a separate job, the only one with `packages: write`.

If the upload stops, **re-run the failed jobs** within 30 days. A version that is published with the same bytes is left as it is, and one with other bytes stops the run. A published version is never replaced.

To use a release, put `@jaeseongs95:registry=https://npm.pkg.github.com` in the `.npmrc` of the project, a token with `read:packages` in your user `~/.npmrc` (`GITHUB_TOKEN` in GitHub Actions), and pin an exact version.

To add a release workflow for a new language root, see [ADDING_A_LANGUAGE.md](ADDING_A_LANGUAGE.md).

## Releasing Python

The version is `version` of `python/pyproject.toml`. Take the same branching steps as for Java, then tag the merge commit on `main` `python-v<version>` and publish a GitHub Release from that tag, not marked as a prerelease. The workflow `.github/workflows/publish-python.yml` checks the tag and the version, verifies the tag commit with `ci-python.yml`, and calls `build-then-publish.yml`: a read-only job builds the wheel, and a separate job uploads the wheel and `SHA256SUMS` to the release. GitHub Packages has no registry for Python packages.

If the upload stops, **re-run the failed jobs** within 30 days. An asset that is there with the same bytes is left as it is, and one with other bytes stops the run.

To use a release, pin the URL of the wheel with its hash and install with `--require-hashes` (see [python/README.md](../python/README.md)). The composite actions, the reusable workflow and the scripts of `shell/` are used by the full commit SHA.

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
