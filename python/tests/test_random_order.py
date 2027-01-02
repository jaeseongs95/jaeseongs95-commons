# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The pytest plugin ``commons_repo.random_order``, run in a project of its own."""

import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

import pytest

from commons_repo import random_order

SOURCE = Path(__file__).resolve().parents[1] / "src"
VARIABLE = "APP_ORDER_SEED"
NAMES = [f"test_{number}" for number in range(12)]


class RunTest(unittest.TestCase):
    def setUp(self):
        self.project = Path(self.enterContext(tempfile.TemporaryDirectory()))
        (self.project / "pytest.ini").write_text("[pytest]\n")
        (self.project / "test_sample.py").write_text("".join(f"def {name}():\n    pass\n" for name in NAMES))

    def run_pytest(self, *arguments, seed=None):
        environment = {key: value for key, value in os.environ.items() if key not in ("PYTEST_ADDOPTS", VARIABLE)}
        environment.update(PYTHONPATH=str(SOURCE), PYTEST_DISABLE_PLUGIN_AUTOLOAD="1")
        if seed is not None:
            environment[VARIABLE] = seed
        return subprocess.run(
            [sys.executable, "-B", "-m", "pytest", "-p", "commons_repo.random_order", "-p", "no:cacheprovider", "-v",
             *arguments],
            cwd=self.project, env=environment, capture_output=True, text=True, check=False)

    def order(self, result):
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        found = re.findall(r"::(test_\d+) PASSED", result.stdout)
        self.assertEqual(sorted(NAMES), sorted(found))
        return found

    # TODO-CASE the seed of the named variable gives one order and another seed another order
    def test_the_seed_of_the_variable_fixes_the_order(self):
        first = self.run_pytest("--seed-variable", VARIABLE, seed="1")

        self.assertEqual(self.order(first), self.order(self.run_pytest("--seed-variable", VARIABLE, seed="1")))
        self.assertNotEqual(self.order(first), self.order(self.run_pytest("--seed-variable", VARIABLE, seed="2")))
        self.assertIn(f"test order seed 1 (run this order again with {VARIABLE}=1)", first.stdout)

    # TODO-CASE without a variable the seed is random and printed
    def test_without_a_variable_the_seed_is_printed(self):
        result = self.run_pytest(seed="1")

        self.order(result)
        self.assertRegex(result.stdout, r"test order seed \d+ \(name a variable with --seed-variable to fix it\)")

    # TODO-CASE a seed that is no whole number stops the run
    def test_a_seed_that_is_no_number_stops_the_run(self):
        result = self.run_pytest("--seed-variable", VARIABLE, seed="x1")

        self.assertEqual(4, result.returncode, result.stdout + result.stderr)
        self.assertIn(f"{VARIABLE} must be a whole number", result.stderr)


class WorkerTest(unittest.TestCase):
    # TODO-CASE the workers of a distributed run take the seed of the run
    def test_a_worker_takes_the_seed_of_the_run(self):
        def config(**more):
            return SimpleNamespace(stash=pytest.Stash(), getoption=lambda name: None, **more)

        controller = config()
        random_order.pytest_configure(controller)
        node = SimpleNamespace(config=controller, workerinput={})
        random_order.pytest_configure_node(node)
        worker = config(workerinput=node.workerinput)
        random_order.pytest_configure(worker)

        self.assertEqual(controller.stash[random_order.SEED], worker.stash[random_order.SEED])
