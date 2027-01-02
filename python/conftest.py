# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The tests of this root run in a random order, with the plugin that the package ships."""

pytest_plugins = ["commons_repo.random_order"]
