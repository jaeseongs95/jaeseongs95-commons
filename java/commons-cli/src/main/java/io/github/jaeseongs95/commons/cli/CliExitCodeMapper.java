// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ExitCodeExceptionMapper;

/** The standard path of Boot from a failed runner to the process exit code (0 means "not mine", Boot then uses 1). */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class CliExitCodeMapper implements ExitCodeExceptionMapper {

    private final CliErrorTranslator translator;

    @Override
    public int getExitCode(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof CliException refusal) {
                return translator.translate(refusal).status().code();
            }
        }
        return 0;
    }
}
