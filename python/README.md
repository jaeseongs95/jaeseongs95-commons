# jaeseongs95-commons (Python)

**English** | [한국어](README.ko.md) · [Repository Root](../README.md)

Independent Python root of `jaeseongs95-commons`: the package `jaeseongs95-commons-repo` (import name `commons_repo`), with tools for the repository of a project. It uses the standard library only and knows nothing about the projects that use it: names, project keys, rules and limits are arguments. The license is Apache-2.0.

## Prerequisites

- Python 3.11 or later
- Git, for the commit checks of a range
- Bash, for the scripts of [`shell/`](../shell/) and the composite actions

## Installing

Each release `python-vX.Y.Z` of this repository carries the wheel and `SHA256SUMS`. Pin the wheel by its hash:

```text
# requirements file
https://github.com/jaeseongs95/jaeseongs95-commons/releases/download/python-vX.Y.Z/jaeseongs95_commons_repo-X.Y.Z-py3-none-any.whl --hash=sha256:<digest from SHA256SUMS>
```

```sh
python -m pip install --require-hashes -r requirements.txt
```

A `commit-msg` hook runs on the machine of a developer, outside the pipeline. Pin its install to one commit of this repository by the full commit hash in the git address, and write that line down in the development guide of your repository:

```sh
python -m pip install "jaeseongs95-commons-repo @ git+https://github.com/jaeseongs95/jaeseongs95-commons.git@<40-digit commit hash>#subdirectory=python"
```

This needs Git, and pip fetches the build requirement `setuptools` from the package index. Keep the line out of a `--require-hashes` file: pip cannot check the hash of a Git address and refuses such a file. Use the same commit hash where the workflows of the repository use the actions of commons, and change them together.

## Commands

Run each with `python -m commons_repo.<name>`; `--help` lists every option.

### `commit_hygiene`

Checks a commit message (`--message-file`), the messages of a range (`--range`) or a branch name (`--branch`). It reports paths of developer machines, markers that silence static analysis, broken commit trailers and whatever the repository names:

| Option | Meaning |
|---|---|
| `--ids FILE` | Patterns of ids, matched when they stand on their own |
| `--rules FILE` | Patterns that are searched as written |
| `--workstation-folder NAME`, `--documented-folder NAME`, `--trailer KEY` | Further names for the path and trailer rules |
| `--exceptions FILE` | Findings that published commits are accepted with: `{"<40 hex digits>": [["category", "token"]]}` |
| `--exclude-ancestors COMMIT` | Leaves the ancestors of a commit out of the range |

A rule file holds one `category: regular expression` on a line; `#` starts a comment line. A file that is missing, holds no rule or holds a wrong one fails the run. An argument `@file` is replaced by the lines of the file, so one file holds the policy for the hook and the pipeline.

A `commit-msg` hook, for a repository that installed the package:

```sh
#!/bin/sh
exec python3 -P -m commons_repo.commit_hygiene --message-file "$1" @.github/commit-hygiene.args
```

### `release_notes_links`

A release page cannot follow the relative links of a release note. This fixes them to the tag:

```sh
python -m commons_repo.release_notes_links docs/release-notes/1.2.0.md v1.2.0 --repo owner/name -o page.md
```

A link whose file is missing fails the run. `--published-at TIME` also requires the date in the title of the note to be the UTC date of that time.

### `sonar_quality_criteria`

Judges one analysis of SonarQube: duplication below `--max-duplication`, no open issue, no hotspot to review, no analysis warning and no suppression setting. The address and the token come from `SONAR_HOST_URL` and `SONAR_TOKEN` (or `--token-file`); they are not printed.

```sh
python -m commons_repo.sonar_quality_criteria --project my-project --revision "$(git rev-parse HEAD)" \
  --report-task build/sonar/report-task.txt --max-duplication 1
```

### `sonar_badges`

Commits the badges of the analysis of a merged release to a branch, through the API of GitHub. `mask-host` hides the server in the log of a job, `release-task <commit> --project KEY --allowed-ref REF` finds the analysis, and `publish` commits the badges (`--project`, `--allowed-ref`, `--branch`, `--badge-dir`, optionally `--readme-file` and `--headline`). Tokens and run values come from the environment; the [action](../.github/actions/sonar-badges/action.yml) lists them.

A `--readme-file` names the README files that show the badges; the badge lines are inserted after the title line once. Its seven labels are the alternative texts of the badges in this order: quality gate, security, reliability, maintainability, coverage, duplicated lines, lines of code.

```json
{"README.md": {"title": "# my-project", "labels": ["Quality Gate", "Security", "Reliability", "Maintainability", "Coverage", "Duplication", "Lines of code"]}}
```

### pytest plugin `random_order`

Runs the tests of pytest in a random order and prints the seed:

```toml
[tool.pytest.ini_options]
addopts = ["-p", "commons_repo.random_order", "--seed-variable", "MY_TEST_SEED"]
```

`MY_TEST_SEED=<seed>` runs that order again. Use `-p` in one place only.

## Actions and workflows

They run from the checkout of the called commit, so nothing is installed. Pin the full commit SHA.

| Path | What it does |
|---|---|
| [`.github/actions/commit-hygiene`](../.github/actions/commit-hygiene/action.yml) | Commit messages and branch name |
| [`.github/actions/release-notes-links`](../.github/actions/release-notes-links/action.yml) | Text of a release page |
| [`.github/actions/sonar-quality`](../.github/actions/sonar-quality/action.yml) | Quality criteria of an analysis |
| [`.github/actions/sonar-badges`](../.github/actions/sonar-badges/action.yml) | README badges |
| [`.github/actions/hide-address`](../.github/actions/hide-address/action.yml) | Masks the address of a server in the log |
| [`.github/actions/fetch-pinned`](../.github/actions/fetch-pinned/action.yml) | Downloads a file and accepts it only with a given SHA-256 |
| [`.github/actions/watch-hung-job`](../.github/actions/watch-hung-job/action.yml) | Java thread dumps shortly before the time limit of a job |
| [`.github/workflows/build-then-publish.yml`](../.github/workflows/build-then-publish.yml) | Reusable workflow: a read-only job builds, another job publishes the verified files |

```yaml
steps:
  - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
    with:
      fetch-depth: 0
      persist-credentials: false
  - uses: jaeseongs95/jaeseongs95-commons/.github/actions/commit-hygiene@<full commit SHA>
    with:
      range: origin/main..HEAD
      arguments-file: .github/commit-hygiene.args
```

The header of each file says which inputs and secrets the caller gives.

## Shell scripts

| Script | Use |
|---|---|
| `shell/fetch-pinned.sh <file> <URL> <SHA-256>...` | Gets a file over HTTPS and keeps it only with an accepted digest |
| `shell/hide-address.sh` | Masks the address in `HIDE_ADDRESS` in the log of a GitHub Actions job |
| `shell/thread-dumps.sh <minutes>` | Writes the threads of every Java program after the minutes |

## Testing

Run inside `python/`:

```sh
python -m pip install --require-hashes -r requirements-dev.txt
python -B -m pytest
```

The tests run in a random order; `COMMONS_TEST_SEED=<seed>` runs the printed order again.

## Releasing

See [docs/RELEASING.md](../docs/RELEASING.md).
