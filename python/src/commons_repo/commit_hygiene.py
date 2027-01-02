# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""Validate public Git commit messages and branch names for repository security hygiene.

Public commit messages and branch names must not expose static-analysis suppression markers or developer workstation paths,
a trailer that a message has must stand on its own line as ``Key: value``, or Git does not read it, and the repository adds
the ids of its own trackers, audits and hosts as rules. Run it on a commit-msg hook file (``--message-file``), on a Git
revision range (``--range``) or on a branch name (``--branch``)::

    python3 -m commons_repo.commit_hygiene (--message-file FILE | --range A..B | --branch NAME)
        [--exclude-ancestors SHA] [--ids FILE]... [--rules FILE]... [--exceptions FILE]
        [--workstation-folder NAME]... [--documented-folder NAME]... [--trailer KEY]...

An argument ``@file`` is replaced by the lines of the file, one argument on a line, so that a commit-msg hook and the checks of a
pipeline share one policy. Pass a branch name or a range as ``--branch=NAME``: a separate argument that starts with ``@`` would
be read as such a file.

A rule file holds lines ``category: regular expression``; blank lines and lines that start with ``#`` are skipped. A file of
``--ids`` holds ids: each pattern matches only where no letter or digit touches it. A file of ``--rules`` is searched as
written. A file without a rule, and a line that is no rule, are errors. The file of ``--exceptions`` is a JSON object that names,
by commit, the findings that were published before the rule that reports them existed:
``{"<40 hex digits>": [["category", "token"]]}``.
"""

from __future__ import annotations

import argparse
import functools
import json
import re
import subprocess
import sys
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from pathlib import Path
from typing import NamedTuple


class Finding(NamedTuple):
    """One prohibited token or broken trailer in a commit message."""

    category: str
    token: str


Rule = tuple[str, re.Pattern[str]]

# The folders of a workstation that a path in a public message must not name, on a drive or through a drive mount.
_WORKSTATION_FOLDERS = ("Users", "home")

# The first folders of a drive path that a public message may name: the data and program folders of Windows, and the system root,
# which "expanded host path" reports with its own token.
_DOCUMENTED_FOLDERS = ("ProgramData", "Program Files", "Windows", "WINNT")

# The trailers that a commit commonly carries.
_TRAILER_KEYS = ("Co-Authored-By", "Signed-off-by")

# Where an ID starts and ends: at any character that is no letter and no digit. An underscore joins an ID to the words of a
# branch name (fix_<ID>_again), so the word boundary of a pattern, which counts it as a letter, is not used for an ID.
_START = r"(?<![A-Za-z0-9])"
_END = r"(?![A-Za-z0-9])"


@dataclass(frozen=True)
class Policy:
    """What a repository adds to the rules of every repository.

    ``rules`` are its own (category, pattern) pairs (see :func:`load_rules`). ``workstation_folders`` are further folder names
    that mark a path of a developer machine, ``documented_folders`` further first folders of a drive path that a public message
    may name, and ``trailers`` further trailer keys that its commits carry.
    """

    rules: tuple[Rule, ...] = ()
    workstation_folders: tuple[str, ...] = ()
    documented_folders: tuple[str, ...] = ()
    trailers: tuple[str, ...] = ()


def load_rules(path: Path, *, bounded: bool) -> list[Rule]:
    """The rules of a rule file; ``bounded`` patterns match only where no letter or digit touches them.

    Raises ValueError for a line that is no ``category: pattern``, for a pattern that does not compile and for a file without a
    rule, so that a mistake in the file never lets a message pass.
    """
    rules: list[Rule] = []
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        if not line.strip() or line.startswith("#"):
            continue
        category, separator, pattern = line.partition(": ")
        if not separator or not category.strip() or not pattern:
            raise ValueError(f"{path}:{number}: not a rule of the form category: pattern")
        try:
            rules.append((category, re.compile(f"{_START}(?:{pattern}){_END}" if bounded else pattern)))
        except re.error as error:
            raise ValueError(f"{path}:{number}: the pattern does not compile: {error}") from None
    if not rules:
        raise ValueError(f"{path}: holds no rule")
    return rules


@functools.lru_cache(maxsize=None)
def _rules(policy: Policy) -> tuple[Rule, ...]:
    """Every rule of ``policy``, its own first, then those of every repository."""
    workstation = "(?:" + "|".join(map(re.escape, _WORKSTATION_FOLDERS + policy.workstation_folders)) + ")"
    trailer = "(?:" + "|".join(map(re.escape, _TRAILER_KEYS + policy.trailers)) + "):"
    # The first folders that another alternative or rule already reports with their own token, or that are no finding.
    named = _DOCUMENTED_FOLDERS + policy.documented_folders + _WORKSTATION_FOLDERS + policy.workstation_folders
    elsewhere = "(?:" + "|".join(map(re.escape, named)) + r")(?![\w.$~+-])"
    # A drive path: a drive letter that does not end a word, a separator and the name of a first folder.
    drive_path = r"(?<![A-Za-z0-9])[A-Za-z]:[/\\](?!" + elsewhere + r")[\w.$~+-]+"
    # The same drive reached through the drive mount of Git Bash or MSYS (/d/...), WSL (/mnt/d/...) or Cygwin (/cygdrive/d/...).
    drive_mount_path = r"(?<![A-Za-z0-9._:/-])(?:/mnt|/cygdrive)?/[A-Za-z]/(?!" + elsewhere + r")[\w.$~+-]+"
    return policy.rules + (
        (
            "static-analysis marker",
            re.compile(
                r"\b(?:java|python|kotlin|javascript|typescript|xml|web|css|docker|yaml|githubactions|plsql|secrets|shell):S\d+\b"
                r"|\b" + "NO" + r"SONAR\b|@Suppress\w*|\bno" + r"inspection\b"
                r"|\b(?:eslint|stylelint|markdownlint|yamllint|shellcheck)[ -]" + r"disable\b|@ts-" + r"(?:ignore|expect-error|nocheck)\b"
                r"|#\s*" + r"(?:noqa|nosec|type:\s*ignore|pyright:\s*ignore|pylint:\s*disable|pragma:\s*no cover)\b"
                r"|\b(?:istanbul|c8|v8|hadolint|zizmor:) " + r"ignore\b|\b(?:CHECKSTYLE|spotless):" + r"off\b"
                + r"|\bsonar\.(?:(?:global|coverage|cpd|test)\.)?exclusions\b"
                + r"|\bsonar\.issue\.(?:ignore|enforce)\b"
                + r"|\bsonar\.skip\b",
                re.IGNORECASE,
            ),
        ),
        (
            # A trailer that lost its line break, joined to the text before it, or the space after its key. Text that only
            # names a key, without an address or a link after it, is no trailer.
            "broken commit trailer",
            re.compile(
                r"(?<=.)" + trailer + r"(?=[^\S\n]*(?:[^<\n]*<[^<>\s]+@[^<>\s]+>|https?://))"
                r"|^" + trailer + r"(?=\S)",
                re.IGNORECASE | re.MULTILINE,
            ),
        ),
        (
            # A workstation folder on a drive (C:\Users\..., D:/home/...). The same folder reached through the drive mount of
            # Git Bash or MSYS (/d/home/...), WSL (/mnt/c/Users/...) or Cygwin (/cygdrive/c/Users/...), and a POSIX home
            # folder (/Users/<name>, /home/<name>), are workstation folders as well. Any other drive path, on the drive or through its mount, is a folder of the
            # workstation too (D:\work\..., /mnt/e/build/...), unless it starts at a documented product location.
            "workstation path",
            re.compile(
                r"[A-Za-z]:[/\\]" + workstation + r"[/\\]"
                r"|(?<![A-Za-z0-9._-])(?:/mnt|/cygdrive)?/[A-Za-z]/" + workstation + r"/"
                r"|(?<![A-Za-z0-9._-])/(?:Users|home)/[A-Za-z0-9._-]+(?:/|\b)"
                r"|" + drive_path + r"|" + drive_mount_path,
                re.IGNORECASE,
            ),
        ),
        (
            # What a shell leaves when it expands a variable of the host where the message meant the variable itself: the
            # system root (%SystemRoot%, %windir%), a drive path glued after a separator, the home folder of root and the
            # temporary folder of macOS. Documented product locations such as C:/ProgramData/<name> or /etc/<name> are not host
            # paths of this kind.
            "expanded host path",
            re.compile(
                r"(?<![A-Za-z0-9])[/\\]?[A-Za-z]:[/\\](?:Windows|WINNT)(?![A-Za-z0-9])"
                r"|[/\\][A-Za-z]:[/\\]"
                r"|(?<![A-Za-z0-9._-])/root/"
                r"|(?<![A-Za-z0-9._-])/(?:private/)?var/folders/",
                re.IGNORECASE,
            ),
        ),
    )


def strip_commit_comments(text: str) -> str:
    """Strip Git commit-msg comment lines (starting with '#') and stop before scissors if present."""
    kept: list[str] = []
    for line in text.splitlines():
        if line.startswith("# ------------------------ >8 ------------------------"):
            break
        if line.lstrip().startswith("#"):
            continue
        kept.append(line)
    return "\n".join(kept)


def check_message(message: str, policy: Policy = Policy(), *, strip_comments: bool = False) -> list[Finding]:
    """Return unique hygiene findings present in ``message`` in rule order."""
    body = strip_commit_comments(message) if strip_comments else message
    findings: list[Finding] = []
    seen: set[tuple[str, str]] = set()
    for category, pattern in _rules(policy):
        for match in pattern.finditer(body):
            key = (category, match.group(0))
            if key not in seen:
                seen.add(key)
                findings.append(Finding(category=category, token=match.group(0)))
    return findings


def _git_output(args: Sequence[str], cwd: Path | None = None) -> str:
    completed = subprocess.run(
        ["git", *args],
        cwd=str(cwd) if cwd else None,
        check=True,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    return completed.stdout


def _commit_exists(rev: str, cwd: Path | None = None) -> bool:
    result = subprocess.run(
        ["git", "cat-file", "-e", f"{rev}^{{commit}}"],
        cwd=str(cwd) if cwd else None,
        capture_output=True,
        text=True,
    )
    return result.returncode == 0


def check_git_range(
    rev_range: str,
    exclude_ancestors: str | None = None,
    *,
    policy: Policy = Policy(),
    cwd: Path | None = None,
    published_exceptions: Mapping[str, frozenset[tuple[str, str]]] | None = None,
) -> list[tuple[str, list[Finding]]]:
    """Check all commit messages in ``rev_range`` (optionally excluding ancestors of ``exclude_ancestors``).

    The findings that ``published_exceptions`` lists for a commit are accepted; every other finding is reported.
    """
    accepted_by_commit = published_exceptions or {}
    log_args = ["log", "-z", "--format=%H%n%B", "--end-of-options", rev_range]
    if exclude_ancestors and _commit_exists(exclude_ancestors, cwd=cwd):
        log_args.append(f"^{exclude_ancestors}")
    log_args.append("--")
    raw = _git_output(log_args, cwd=cwd)
    violations: list[tuple[str, list[Finding]]] = []
    for record in raw.split("\0"):
        if not record:
            continue
        sha_raw, sep, msg = record.partition("\n")
        sha = sha_raw.strip()
        if not sep or not sha:
            continue
        accepted = accepted_by_commit.get(sha, frozenset())
        findings = [f for f in check_message(msg, policy, strip_comments=False) if (f.category, f.token) not in accepted]
        if findings:
            violations.append((sha, findings))
    return violations


def load_exceptions(path: Path) -> dict[str, frozenset[tuple[str, str]]]:
    """The accepted findings of the JSON file of ``--exceptions``."""
    data = json.loads(path.read_text(encoding="utf-8"))
    accepted: dict[str, frozenset[tuple[str, str]]] = {}
    if not isinstance(data, dict):
        raise ValueError(f"{path}: not an object of commits")
    for sha, findings in data.items():
        valid = re.fullmatch(r"[0-9a-f]{40}", sha) and isinstance(findings, list) and findings and all(
            isinstance(item, list) and len(item) == 2 and all(isinstance(part, str) for part in item) for item in findings)
        if not valid:
            raise ValueError(f"{path}: {sha!r} is no commit with a list of [category, token] pairs")
        accepted[sha] = frozenset((category, token) for category, token in findings)
    return accepted


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="commit_hygiene", description="Check public Git commit messages and branch names for hygiene.",
        fromfile_prefix_chars="@")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--message-file", help="Path to a commit message file (comments ignored).")
    group.add_argument("--range", help="Git revision range to inspect with git log.")
    group.add_argument("--branch", help="Branch name to inspect.")
    parser.add_argument("--exclude-ancestors",
                        help="Optional commit SHA whose reachable ancestors are excluded when checking --range.")
    parser.add_argument("--ids", action="append", default=[], type=Path, help="Rule file of ids; may be repeated.")
    parser.add_argument("--rules", action="append", default=[], type=Path,
                        help="Rule file whose patterns are searched as written; may be repeated.")
    parser.add_argument("--exceptions", type=Path, help="JSON file of the accepted findings of published commits.")
    parser.add_argument("--workstation-folder", action="append", default=[], help="Further folder of a developer machine.")
    parser.add_argument("--documented-folder", action="append", default=[], help="Further first folder a path may name.")
    parser.add_argument("--trailer", action="append", default=[], help="Further trailer key that commits carry.")
    return parser


def _report(findings: list[Finding], where: str) -> int:
    if not findings:
        return 0
    print(f"commit-hygiene: prohibited text or broken trailer in {where}:", file=sys.stderr)
    for item in findings:
        print(f"  - [{item.category}] {item.token}", file=sys.stderr)
    return 1


def main(argv: Sequence[str] | None = None) -> int:
    """CLI entry point returning 0 on clean input and 1 on hygiene violation or error."""
    args = _build_parser().parse_args(argv)
    try:
        rules = [rule for path in args.rules for rule in load_rules(path, bounded=False)]
        rules += [rule for path in args.ids for rule in load_rules(path, bounded=True)]
        exceptions = load_exceptions(args.exceptions) if args.exceptions else {}
    except (OSError, ValueError) as failure:
        print(f"commit-hygiene: {failure}", file=sys.stderr)
        return 1
    policy = Policy(tuple(rules), tuple(args.workstation_folder), tuple(args.documented_folder), tuple(args.trailer))
    if args.message_file is not None:
        path = Path(args.message_file)
        if not path.is_file():
            print(f"commit-hygiene: message file not found: {path}", file=sys.stderr)
            return 1
        message = path.read_text(encoding="utf-8", errors="replace")
        return _report(check_message(message, policy, strip_comments=True), "commit message")
    if args.branch is not None:
        return _report(check_message(args.branch, policy), "branch name")

    try:
        violations = check_git_range(args.range, args.exclude_ancestors, policy=policy, published_exceptions=exceptions)
    except subprocess.CalledProcessError as exc:
        detail = exc.stderr.strip() or exc.stdout.strip() or str(exc)
        print(f"commit-hygiene: git failed: {detail}", file=sys.stderr)
        return 1

    if not violations:
        return 0
    print(f"commit-hygiene: {len(violations)} commit(s) violate public commit message hygiene:", file=sys.stderr)
    for sha, findings in violations:
        summary = ", ".join(f"{f.token} ({f.category})" for f in findings)
        print(f"  - {sha[:8]}: {summary}", file=sys.stderr)
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
