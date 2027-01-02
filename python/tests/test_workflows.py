# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The workflows and composite actions that belong to this root, read as text."""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = [ROOT / ".github" / "workflows" / name for name in ("build-then-publish.yml", "ci-python.yml", "publish-python.yml")]
ACTIONS = sorted((ROOT / ".github" / "actions").glob("*/action.yml"))
FILES = WORKFLOWS + ACTIONS
PINNED = re.compile(r"[\w.-]+/[\w.-]+(?:/[\w./-]+)?@[0-9a-f]{40} # v\d+\.\d+\.\d+")


def scripts(text):
    """The text of every ``run`` of a workflow or action: the rest of its line, or the block that is indented below it."""
    lines = text.splitlines()
    for at, line in enumerate(lines):
        found = re.match(r"( *)(- )?run: *(.*)$", line)
        if not found:
            continue
        if not re.fullmatch(r"[|>][+-]?", found[3]):
            yield found[3]
            continue
        indent = len(found[1]) + len(found[2] or "")
        block = []
        for inner in lines[at + 1:]:
            if inner.strip() and len(inner) - len(inner.lstrip()) <= indent:
                break
            block.append(inner)
        yield "\n".join(block)


def job(workflow, name):
    text = (ROOT / ".github" / "workflows" / workflow).read_text(encoding="utf-8")
    return re.search(rf"(?ms)^  {name}:\n(.*?)(?=^  [\w-]+:\n|\Z)", text)[1]


class RulesTest(unittest.TestCase):
    # TODO-CASE every external action is pinned to a commit with its version
    def test_external_actions_are_pinned(self):
        self.assertEqual(7, len(ACTIONS))
        for file in FILES:
            for used in re.findall(r"(?m)^ *(?:- )?uses: *(.+?) *$", file.read_text(encoding="utf-8")):
                if not used.startswith("./"):
                    self.assertRegex(used, PINNED, file)

    # TODO-CASE no checkout keeps its credentials
    def test_checkouts_keep_no_credentials(self):
        for file in FILES:
            text = file.read_text(encoding="utf-8")
            self.assertEqual(len(re.findall(r"uses: actions/checkout@", text)),
                             len(re.findall(r"(?m)^ *persist-credentials: false$", text)), file)

    # TODO-CASE no script holds an expression so an input reaches the shell only through the environment
    def test_no_script_holds_an_expression(self):
        found = 0
        for file in FILES:
            for script in scripts(file.read_text(encoding="utf-8")):
                found += 1
                self.assertNotIn("${{", script, file)
        self.assertGreater(found, len(ACTIONS))

    # TODO-CASE every file of this repository that an action runs exists
    def test_every_file_that_an_action_runs_exists(self):
        for file in ACTIONS:
            paths = re.findall(r"\$ACTION_PATH/\.\./\.\./\.\./([\w./-]+)", file.read_text(encoding="utf-8"))
            self.assertTrue(paths, file)
            for path in paths:
                self.assertTrue((ROOT / path).is_file(), f"{file}: {path}")

    # TODO-CASE the job that builds holds no write permission and the job that publishes checks nothing out
    def test_building_and_publishing_are_apart(self):
        build = job("build-then-publish.yml", "build")
        publish = job("build-then-publish.yml", "publish")

        self.assertIn("contents: read", build)
        self.assertNotIn(": write", build)
        self.assertNotIn("actions/checkout", publish)
        self.assertIn("needs: build", publish)
        for name in ("check", "test"):
            self.assertNotIn(": write", job("publish-python.yml", name))
        self.assertIn("contents: write", job("publish-python.yml", "package"))
