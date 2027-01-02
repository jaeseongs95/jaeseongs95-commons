# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# is_repo <owner/name> and is_release_tag <vX.Y.Z>: whether the whole value has that form.

# The whole value has to match: a line-by-line tool would accept a value with a good line and any other line.
is_repo() {
  case $1 in
    *[!A-Za-z0-9_./-]*|*..*|/*|*/|./*|*/.|*/*/*) return 1 ;;
    */*) ;;
    *) return 1 ;;
  esac
  owner=${1%%/*}
  project=${1#*/}
  # Bounds of the scripts: argument file, names and numbers that the server also accepts.
  [ "${#owner}" -le 100 ] && [ "${#project}" -le 100 ]
}

is_release_tag() {
  numbers=${1#v}
  [ "v$numbers" = "$1" ] || return 1
  case $numbers in
    # Bounds of the scripts: argument file, names and numbers that the server also accepts.
    *[!0123456789.]*|.*|*.|*..*|*.*.*.*|0[0123456789]*|*.0[0123456789]*|*[0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789][0123456789]*) return 1 ;;
    *.*.*) return 0 ;;
    *) return 1 ;;
  esac
}
