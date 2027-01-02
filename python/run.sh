#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
#
# Runs a command of commons_repo from this checkout, without installing it. The composite actions of this repository call it.
#
#   run.sh <module> [argument]...
#
# It needs Python 3.11 or later as python3 or python. -P keeps the folder it is called from, which may hold the code of a pull
# request, off the import path.
set -euo pipefail

source="$(cd "$(dirname "$0")" && pwd)/src"
python=""
# the first that runs and is new enough: on Windows a python3 on the path may only be a pointer to the store
for candidate in python3 python; do
  if "$candidate" -c 'import sys; sys.exit(sys.version_info < (3, 11))' > /dev/null 2>&1; then
    python="$candidate"
    break
  fi
done
if [[ -z "$python" ]]; then
  echo "::error::Python 3.11 or later is needed as python3 or python." >&2
  exit 1
fi
module="$1"
shift
PYTHONPATH="$source" exec "$python" -P -B -m "commons_repo.$module" "$@"
