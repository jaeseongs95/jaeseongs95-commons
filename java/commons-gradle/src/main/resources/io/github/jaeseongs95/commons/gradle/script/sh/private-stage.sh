# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# The private temporary folder of a script. Including this sets the traps, so that the folder goes away however the script
# ends, and make_private_stage makes the folder TMP_STAGE that only its owner may use. SIG_DIR is the folder that
# release-verify makes for a signature check; the same cleanup removes it. Needs the function die.

TMP_STAGE=
SIG_DIR=
cleanup() {
  [ -z "$SIG_DIR" ] || rm -rf -- "$SIG_DIR"
  [ -z "$TMP_STAGE" ] || rm -rf -- "$TMP_STAGE"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

make_private_stage() {
  TMP_STAGE=$(umask 077 && mktemp -d) || die "cannot create private staging directory"
  chmod 0700 "$TMP_STAGE"
}
