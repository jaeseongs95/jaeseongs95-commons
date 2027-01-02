#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
#
# Gets a file of a release over HTTPS and accepts it only with one of the SHA-256 digests that are given, so that the repository
# holds no copy of it. A file that an earlier run left at the place is taken when its digest is accepted; otherwise it is
# downloaded. A download that has another digest is removed.
#
#   fetch-pinned.sh <file to write> <https URL> <SHA-256>...
set -euo pipefail

if (($# < 3)); then
  echo "usage: fetch-pinned.sh <file to write> <https URL> <SHA-256>..." >&2
  exit 2
fi
target="$1"
url="$2"
shift 2
for digest in "$@"; do
  if [[ ! "$digest" =~ ^[0-9a-f]{64}$ ]]; then
    echo "::error::$digest is no SHA-256 in lower case."
    exit 2
  fi
done
known=" $* "
if [[ "$url" != https://* ]]; then
  echo "::error::The address must start with https://."
  exit 2
fi

# the digest is read from the input: given a path with a backslash, as the runners of Windows pass it, sha256sum starts its
# line with a backslash
digest_of() {
  if command -v sha256sum > /dev/null; then
    sha256sum < "$1" | cut -d ' ' -f 1
  else
    shasum -a 256 < "$1" | cut -d ' ' -f 1
  fi
}

accepted() {
  [[ -f "$target" && "$known" == *" $(digest_of "$target") "* ]]
}

if ! accepted; then
  curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' --tlsv1.2 --retry 3 --output "$target" \
    -- "$url"
  if ! accepted; then
    echo "::error::The file downloaded from $url has the SHA-256 $(digest_of "$target"), which is not accepted."
    rm -f -- "$target"
    exit 1
  fi
fi
echo "$target with the SHA-256 $(digest_of "$target") is at its place."
