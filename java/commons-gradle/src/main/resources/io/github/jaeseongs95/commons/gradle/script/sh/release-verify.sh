# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# Checks of a signed release. Needs release-names, the function die, the variable RELEASE_SIGNING_KEY (the line of the
# public key) and an empty SIG_DIR that the cleanup of the script removes. Call require_sha256_tool before a digest.
# verify_release_version sets RESOLVED_TAG.

# ssh-keygen is taken from /usr/bin or /bin only. A script that the user runs with their own rights may set this to 1 after the
# include, and the one on PATH is then taken where neither has it.
SSH_KEYGEN_FROM_PATH=

require_sha256_tool() {
  if command -v sha256sum >/dev/null 2>&1; then
    HASH_TOOL=sha256sum
  elif command -v shasum >/dev/null 2>&1; then
    HASH_TOOL=shasum
  else
    die "sha256sum or shasum is required to verify release JARs"
  fi
}

compute_sha256() {
  if [ "$HASH_TOOL" = sha256sum ]; then
    sha256sum < "$1" | awk '{print tolower($1)}'
  else
    shasum -a 256 < "$1" | awk '{print tolower($1)}'
  fi
}

# The digest of the file with the name, or nothing. The rule of every reader of this file: a line is empty, a comment, or the
# digest and the plain name of one file, and no two names differ only in case.
sums_entry() {
  LC_ALL=C awk -v target="$2" '
    { sub(/\r$/, ""); if (/[\r\v\f]/) { bad = 1; exit }
      sub(/^[ \t]+/, ""); sub(/[ \t]+$/, ""); if ($0 == "" || /^#/) next }
    { name = $2; sub(/^\*/, "", name); key = tolower(name); stem = key; sub(/\..*$/, "", stem)
      if ($0 !~ /^[0-9a-fA-F]+[ \t]+\*?[A-Za-z0-9._-]+$/ || length($1) != 64 || name ~ /\.$/ \
          || stem ~ /^(con|prn|aux|nul|com[0-9]|lpt[0-9])$/ || key in seen) { bad = 1; exit }
      seen[key] = 1; if (name == target) val = tolower($1) }
    END { if (bad) exit 1; print val }
  ' "$1" || die "SHA256SUMS has a malformed line or more than one entry for one file"
}

verify_sha256_entry() {
  expected=$(sums_entry "$1" "$3") || exit 1
  [ -n "$expected" ] || die "SHA256SUMS has no entry for $3"
  actual=$(compute_sha256 "$2")
  [ "$actual" = "$expected" ] || die "SHA-256 verification failed for $3"
}

verify_release_signature() {
  sums_file=$1
  sig_file=$2
  ssh_keygen=
  for candidate in /usr/bin/ssh-keygen /bin/ssh-keygen; do
    if [ -x "$candidate" ]; then ssh_keygen=$candidate; break; fi
  done
  if [ -z "$ssh_keygen" ]; then
    [ -n "$SSH_KEYGEN_FROM_PATH" ] || die "ssh-keygen (OpenSSH 8.0 or newer) is required in /usr/bin or /bin"
    ssh_keygen=$(command -v ssh-keygen) || die "ssh-keygen (OpenSSH 8.0 or newer) is required to verify the release signature"
  fi
  [ -s "$sig_file" ] || die "SHA256SUMS.sig is missing or empty; unsigned releases are refused"
  SIG_DIR=$(umask 077 && mktemp -d) || die "cannot create private directory for signature verification"
  chmod 0700 "$SIG_DIR"
  allowed_file=$SIG_DIR/allowed_signers
  printf '@@SIGNER@@ namespaces="@@SIGNER@@" %s\n' "$RELEASE_SIGNING_KEY" > "$allowed_file"
  if detail=$("$ssh_keygen" -Y verify -f "$allowed_file" -I @@SIGNER@@ -n @@SIGNER@@ -s "$sig_file" < "$sums_file" 2>&1); then
    rm -rf -- "$SIG_DIR"
    SIG_DIR=
    return 0
  fi
  rm -rf -- "$SIG_DIR"
  SIG_DIR=
  detail=$(printf '%s\n' "$detail" | sed -n '1p')
  die "invalid SHA256SUMS signature ($detail)"
}

verify_release_version() {
  sums_file=$1
  expected=$2
  first_line=$(sed -n '1p' "$sums_file" | tr -d '\r')
  tag=${first_line#'# @@SIGNER@@ '}
  if [ "$tag" = "$first_line" ] || ! is_release_tag "$tag"; then
    die "signed SHA256SUMS first line is not '# @@SIGNER@@ vX.Y.Z'"
  fi
  if [ "$expected" != latest ] && [ "$tag" != "$expected" ]; then
    die "signed SHA256SUMS belongs to $tag, not $expected"
  fi
  RESOLVED_TAG=$tag
}
