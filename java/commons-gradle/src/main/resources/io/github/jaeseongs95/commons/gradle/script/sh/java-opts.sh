# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
# Puts the words of JAVA_OPTS (separated by white space, taken literally: no quoting and no file name patterns) in front of
# "$@", in their order. Include it where "$@" is the rest of the command line, so that a word of JAVA_OPTS comes after what
# the script puts in front later and wins over it. Secrets do not belong in JAVA_OPTS or in arguments.

REMAINING_OPTS="${JAVA_OPTS:-}"
while [ -n "$REMAINING_OPTS" ]; do
    LAST_WORD="${REMAINING_OPTS##*[[:space:]]}"
    if [ -n "$LAST_WORD" ]; then
        set -- "$LAST_WORD" "$@"
        REMAINING_OPTS="${REMAINING_OPTS%"$LAST_WORD"}"
    else
        REMAINING_OPTS="${REMAINING_OPTS%?}"
    fi
done
