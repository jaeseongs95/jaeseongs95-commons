// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.webfixture;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;

/** A controller that handles an exception of its own. */
@RestController
public class HandlingController {

    @ExceptionHandler(IllegalStateException.class)
    public String handle() {
        return "handled";
    }
}
