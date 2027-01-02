// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

/** Helpers that {@link InheritingHandler} inherits: each does what the same helper of {@link FatHandler} does. */
public abstract class BaseHandler implements DefaultHandling {

    protected final FixtureService service = new FixtureService();

    protected static String stripped(String value) {
        return value.strip();
    }

    protected String once(String value) {
        return service.first(value);
    }

    protected String both(String value) {
        return service.second(service.first(value));
    }

    protected String choosing(String value, Boolean flag) {
        return Boolean.TRUE.equals(flag) ? value : "";
    }

    protected String templated(String value) {
        return service.first(hook(value));
    }

    protected String hook(String value) {
        return value;
    }
}
