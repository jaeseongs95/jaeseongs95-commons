// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

/** What {@link InheritingPresenter} inherits: a way to a service. */
public abstract class BasePresenter {

    public String reaching(FixtureService service, String value) {
        return service.second(value);
    }
}
