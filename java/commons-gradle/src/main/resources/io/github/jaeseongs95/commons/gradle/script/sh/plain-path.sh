# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# check_no_symlink_ancestors <path> <label> and copy_regular_no_link <source> <target> <label>. Needs the function die.

check_no_symlink_ancestors() {
  target=$1
  label=$2
  cur=$target
  while [ "${cur%/}" != "$cur" ] && [ "$cur" != "/" ]; do cur=${cur%/}; done
  while [ -n "$cur" ] && [ "$cur" != "/" ] && [ "$cur" != "." ]; do
    [ ! -L "$cur" ] || die "$label crosses a symbolic link: $cur"
    parent=$(dirname -- "$cur")
    while [ "${parent%/}" != "$parent" ] && [ "$parent" != "/" ]; do parent=${parent%/}; done
    [ "$parent" != "$cur" ] || break
    cur=$parent
  done
  case $target in
    /*) ;;
    *)
      cur=$PWD
      while [ -n "$cur" ] && [ "$cur" != "/" ] && [ "$cur" != "." ]; do
        [ ! -L "$cur" ] || die "$label crosses a symbolic link: $cur"
        parent=$(dirname -- "$cur")
        [ "$parent" != "$cur" ] || break
        cur=$parent
      done
      ;;
  esac
}

copy_regular_no_link() {
  src=$1
  dst=$2
  label=$3
  [ ! -L "$src" ] && [ -f "$src" ] || die "$label is missing or not a regular file: $src"
  cp -P -- "$src" "$dst" || die "cannot copy $label"
  [ ! -L "$dst" ] && [ -f "$dst" ] || die "$label is not a regular file after staging"
}
