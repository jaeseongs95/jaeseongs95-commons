# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The wheel of this root, built and installed the way a consumer installs it: by its hash."""

import hashlib
import shutil
import subprocess
import sys
import tempfile
import unittest
import venv
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def run(*command, cwd):
    result = subprocess.run([str(part) for part in command], cwd=cwd, capture_output=True, text=True, check=False)
    assert result.returncode == 0, result.stdout + result.stderr
    return result.stdout


class WheelTest(unittest.TestCase):
    # TODO-CASE the wheel installs by its hash and its commands run without another package
    def test_the_wheel_installs_by_its_hash_and_runs(self):
        folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        # a copy, because a build writes into the folder it builds
        source = shutil.copytree(ROOT, folder / "source",
                                 ignore=shutil.ignore_patterns("__pycache__", "*.egg-info", "build", "dist", ".*"))
        run(sys.executable, "-m", "pip", "--disable-pip-version-check", "wheel", "--no-deps", "--no-index",
            "--no-build-isolation", "--wheel-dir", folder / "dist", source, cwd=folder)
        [wheel] = (folder / "dist").iterdir()
        digest = hashlib.sha256(wheel.read_bytes()).hexdigest()
        (folder / "dist" / "requirements.txt").write_text(f"./{wheel.name} --hash=sha256:{digest}\n")

        venv.EnvBuilder(with_pip=True).create(folder / "venv")
        [python] = [path for path in (folder / "venv" / "bin" / "python", folder / "venv" / "Scripts" / "python.exe")
                    if path.exists()]
        run(python, "-m", "pip", "--disable-pip-version-check", "install", "--require-hashes", "--no-index", "-r",
            "requirements.txt", cwd=folder / "dist")

        run(python, "-P", "-c", "import commons_repo.sonar_badges, commons_repo.sonar_quality_criteria", cwd=folder)
        run(python, "-P", "-m", "commons_repo.commit_hygiene", "--branch=develop", cwd=folder)
        (folder / "note.md").write_text("[a](a.md)\n", encoding="utf-8")
        text = run(python, "-P", "-m", "commons_repo.release_notes_links", "note.md", "v1.0.0", "--repo", "owner/app",
                   cwd=folder)
        self.assertEqual("[a](https://github.com/owner/app/blob/v1.0.0/a.md)\n", text)
