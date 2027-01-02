# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The bash of this computer for the tests of the shell scripts."""

import os
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def bash() -> str:
    """The first bash that can read a path of this computer. A bash of another system, which the path may hold, cannot."""
    git = shutil.which("git")
    candidates = []
    if git:
        candidates += [parent / "bin" / name for parent in Path(git).resolve().parents[:3] for name in ("bash", "bash.exe")]
    candidates += [Path(folder) / name for folder in os.get_exec_path() for name in ("bash", "bash.exe")]
    for candidate in candidates:
        if candidate.is_file():
            probe = subprocess.run([str(candidate), "-c", 'test -f "$1"', "probe", str(Path(__file__))],
                                   capture_output=True, check=False)
            if probe.returncode == 0:
                return str(candidate)
    raise AssertionError("these tests need a bash")


def run(script: Path, *arguments: str, environment: dict[str, str] | None = None, programs: Path | None = None,
        cwd: Path | None = None) -> subprocess.CompletedProcess[str]:
    """Runs ``script`` with bash. The programs of the folder ``programs`` come before those of the computer."""
    command = [bash(), script.as_posix(), *arguments]
    if programs is not None:
        # bash itself gives the folder its own form of the path, and puts it in front of what its start added to PATH
        command[1:1] = ["-c", 'cd "$1" && fake="$PWD" && cd "$2" && shift 2 && PATH="$fake:$PATH" exec bash "$@"',
                        "run", str(programs), str(cwd or programs)]
    return subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace", cwd=cwd,
                          env={**os.environ, **(environment or {})}, stdin=subprocess.DEVNULL, check=False)


def program(folder: Path, name: str, body: str) -> None:
    """Writes a program of bash that stands in for the program of that name."""
    file = folder / name
    file.write_text("#!/usr/bin/env bash\n" + body, encoding="utf-8", newline="\n")
    file.chmod(0o755)
