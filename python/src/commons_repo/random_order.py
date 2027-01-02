# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""A pytest plugin that runs the tests in a random order, so that a test that starts from what another one left fails in some run.

Load it with ``-p commons_repo.random_order``, or with ``pytest_plugins`` in the conftest of the root folder. The seed of a run is
printed at its end. ``--seed-variable NAME`` names the environment variable that fixes the seed, so that an order can be run again;
it is usually set once, in ``addopts``.
"""

import os
import random

import pytest

SEED = pytest.StashKey[int]()
# the key under which a run of pytest-xdist hands its seed to its workers, which must all collect in one order
WORKER_SEED = "commons_random_order_seed"


def pytest_addoption(parser):
    parser.addoption("--seed-variable", metavar="NAME", help="environment variable that holds the seed of the test order")


def pytest_configure(config):
    handed = getattr(config, "workerinput", {}).get(WORKER_SEED)
    name = config.getoption("seed_variable")
    given = os.environ.get(name) if name else None
    if handed is not None:
        config.stash[SEED] = handed
    elif given:
        if not given.isdecimal():
            raise pytest.UsageError(f"{name} must be a whole number, not {given!r}")
        config.stash[SEED] = int(given)
    else:
        config.stash[SEED] = random.randrange(2**32)


@pytest.hookimpl(optionalhook=True)
def pytest_configure_node(node):
    node.workerinput[WORKER_SEED] = node.config.stash[SEED]


def pytest_collection_modifyitems(config, items):
    random.Random(config.stash[SEED]).shuffle(items)


def pytest_terminal_summary(terminalreporter, config):
    seed = config.stash[SEED]
    name = config.getoption("seed_variable")
    again = f" (run this order again with {name}={seed})" if name else " (name a variable with --seed-variable to fix it)"
    terminalreporter.write_line(f"test order seed {seed}{again}")
