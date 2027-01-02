#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
#
# Hides the address of a server in the log of a job of GitHub Actions: the value of HIDE_ADDRESS, which comes through the
# environment as no argument of a command may hold a secret. The runner hides a secret as it is and no part of it, while an
# error of a program names the host alone or the number behind it. An empty value hides nothing.
set -eu

url="$(printf '%s' "${HIDE_ADDRESS:-}" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//')"
authority="${url#*://}"
authority="${authority%%/*}"
address="${authority##*@}"
password=""
case "$authority" in
  *:*@*)
    password="${authority%@*}"
    password="${password#*:}"
    ;;
esac
case "$address" in
  \[*)
    host="${address#?}"
    host="${host%%]*}"
    ;;
  *) host="${address%%:*}" ;;
esac
if [ -z "$host" ]; then
  exit 0
fi

# The numbers of the host, one on a line. The shell of the Windows runners has no getent, but those runners have PowerShell. A
# host that this computer cannot look up has no number to hide.
numbers() {
  if command -v getent > /dev/null; then
    getent ahosts "$host" 2> /dev/null | awk '{print $1}' | sort -u
  elif command -v pwsh > /dev/null; then
    LOOKUP_HOST="$host" pwsh -NoProfile -NonInteractive \
      -Command '[System.Net.Dns]::GetHostAddresses($env:LOOKUP_HOST).IPAddressToString' 2> /dev/null | tr -d '\r' | sort -u
  fi
}

{
  printf '%s\n' "$authority" "$address" "$host" "$password"
  numbers
} | awk 'NF && !seen[$0]++' | while IFS= read -r part; do
  printf '::add-mask::%s\n' "$part"
done
