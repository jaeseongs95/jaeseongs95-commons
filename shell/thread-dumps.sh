#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
#
# Writes the threads of every Java program of this account to standard output after a number of minutes.
#
#   thread-dumps.sh <minutes>
#
# A job that is stopped by its time limit has ended its programs before the next step runs, and then nobody can tell what a test
# was waiting for. A job starts this script in the background a little before its limit, and shows the file when it did not end
# well. jcmd of a JDK must be on the path.
set -euo pipefail

# an arithmetic expansion runs what its operand holds, so only digits reach it
if (($# != 1)) || [[ ! "$1" =~ ^(0|[1-9][0-9]{0,4})$ ]]; then
  echo "usage: thread-dumps.sh <minutes>" >&2
  exit 2
fi

sleep "$(($1 * 60))"
date -u +'%Y-%m-%dT%H:%M:%SZ'
jcmd -l | while read -r process _; do
  echo "== process $process"
  # one that ended since the list was made has no threads
  jcmd "$process" Thread.print -l || true
done
