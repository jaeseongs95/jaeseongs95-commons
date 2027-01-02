// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the frame itself refuses a command line, and the ones any command shares. Their texts come with this module; a bundle of the program goes before them. */
@RequiredArgsConstructor
public enum CliError implements ErrorKey {

    /** The line names no command. */
    MISSING_COMMAND("error.MISSING_COMMAND"),
    /** The first word is no command. */
    UNKNOWN_COMMAND("error.UNKNOWN_COMMAND"),
    /** A required argument is not given. */
    MISSING_ARGUMENT("error.MISSING_ARGUMENT"),
    /** More arguments than the command takes. */
    TOO_MANY_ARGUMENTS("error.TOO_MANY_ARGUMENTS"),
    /** The line carries a secret. */
    SECRET_ON_COMMAND_LINE("error.SECRET_ON_COMMAND_LINE"),
    /** A value or a file is not valid UTF-8. */
    INVALID_ENCODING("error.INVALID_ENCODING"),
    /** A file stands where a folder belongs, or the other way round, or it is a link. */
    UNEXPECTED_FILE_TYPE("error.UNEXPECTED_FILE_TYPE"),
    /** Writing failed. */
    IO_FAILED("error.IO_FAILED"),
    /** An option that needs a value has none. */
    MISSING_OPTION_VALUE("error.MISSING_OPTION_VALUE"),
    /** An option that the command does not declare. */
    UNKNOWN_OPTION("error.UNKNOWN_OPTION"),
    /** A value that the option does not take. */
    INVALID_OPTION_VALUE("error.INVALID_OPTION_VALUE");

    /** The key of the message. */
    @Getter
    private final String messageKey;
}
