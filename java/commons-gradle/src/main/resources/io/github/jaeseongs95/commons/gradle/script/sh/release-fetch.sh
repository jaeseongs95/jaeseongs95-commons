# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# release_url <address of the repository> <latest or vX.Y.Z> sets base_url to the folder of the files of that release, and
# fetch <name> <most bytes> downloads one of them. Needs the function die, curl, and a private folder TMP_STAGE (private-stage).

release_url() {
  if [ "$2" = "latest" ]; then
    base_url="$1/releases/latest/download"
  else
    base_url="$1/releases/download/$2"
  fi
}

# Downloads "$base_url/$1" into the stage. A connection gets 15 seconds, as in the Java commands. $2 is the most bytes that the file may
# have (0: any size). A file that fails is not used, whatever part of it is there.
# No limit on the whole download: it fails only when less than 1 byte a second arrives for 60 seconds.
fetch() {
  curl -fsSL --proto '=https' --proto-redir '=https' --tlsv1.2 --max-redirs 5 --connect-timeout 15 --speed-limit 1 --speed-time 60 --max-filesize "$2" \
    "$base_url/$1" -o "$TMP_STAGE/$1" || die "failed to download $1 from $base_url"
}
