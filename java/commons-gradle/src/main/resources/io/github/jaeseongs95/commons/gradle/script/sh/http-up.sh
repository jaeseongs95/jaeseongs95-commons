# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# http_up <port> <path> <seconds>: succeeds when the server on the loopback address answers the path with status 200 within
# the seconds. Bash only.

http_up() {
  local status
  # Bash opens the connection itself, so no other program is needed for it, and no proxy of the environment is asked. A
  # connection that nobody accepts ends with the time that the caller gives the whole check.
  {
    printf 'GET %s HTTP/1.1\r\nHost: 127.0.0.1:%s\r\nConnection: close\r\n\r\n' "$2" "$1" >&3
    IFS= read -r -t "$3" status <&3 || return 1
  } 3<> "/dev/tcp/127.0.0.1/$1" || return 1
  [[ "$status" =~ ^HTTP/1\.[01][[:space:]]200([[:space:]]|$) ]]
}
