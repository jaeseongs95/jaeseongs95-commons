// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

import java.util.List;

/** A handler class whose faults are in what it inherits; {@code clean} and {@code cleanStatic} are as they should be. */
public final class InheritingHandler extends BaseHandler {

    private final InheritingPresenter presenter = new InheritingPresenter();

    @Handler
    public String clean(String value) {
        return once(value);
    }

    @Handler
    public String cleanStatic(String value) {
        return service.first(stripped(value));
    }

    @Handler
    public String inheritedCalls(String value) {
        return both(value);
    }

    @Handler
    public String superCalls(String value) {
        return super.both(value);
    }

    @Handler
    public List<String> inheritedReference(List<String> values) {
        return values.stream().map(this::both).toList();
    }

    @Handler
    public String inheritedBranch(String value, Boolean flag) {
        return service.first(choosing(value, flag));
    }

    @Handler
    public String overriddenBranch(String value) {
        return templated(value);
    }

    @Handler
    public String defaultCalls(String value) {
        return twice(service, value);
    }

    @Handler
    public String collaboratorInherited(String value) {
        return service.first(presenter.reaching(service, value));
    }

    @Override
    protected String hook(String value) {
        return value.isEmpty() ? "-" : value;
    }
}
