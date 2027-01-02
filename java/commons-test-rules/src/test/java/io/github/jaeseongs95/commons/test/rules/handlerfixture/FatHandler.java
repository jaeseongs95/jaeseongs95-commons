// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * A handler class that does what a handler must never do: it calls two service methods (also one through a method reference,
 * through a private helper, and through a class of its module), it calls none, it branches (an {@code if}, a conditional
 * expression, a branch in a lambda, a branch in a private helper or in a lambda of the helper). {@code clean},
 * {@code cleanPresenter} and {@code cleanHelper} are the ones that are as they should be.
 */
public final class FatHandler {

    private final FixtureService service = new FixtureService();
    private final FixturePresenter presenter = new FixturePresenter();

    @Handler
    public String clean(String value) {
        return service.first(value);
    }

    @Handler
    public String cleanPresenter(String value) {
        return presenter.show(service.first(value));
    }

    @Handler
    public String cleanHelper(String value) {
        return service.first(stripped(value));
    }

    @Handler
    public String twoCalls(String value) {
        return service.second(service.first(value));
    }

    @Handler
    public List<String> methodReference(String value, List<String> values) {
        return Stream.concat(values.stream().map(service::second), Stream.of(service.first(value))).toList();
    }

    @Handler
    public String noCall(String value) {
        return value;
    }

    @Handler
    public String branch(String value, Boolean flag) {
        if (Boolean.TRUE.equals(flag)) {
            return service.first(value);
        }
        return value;
    }

    @Handler
    public String ternary(String value, Boolean flag) {
        return service.first(Boolean.TRUE.equals(flag) ? value : "");
    }

    @Handler
    public List<String> lambdaBranch(List<String> values) {
        return values.stream().map(value -> value.isEmpty() ? "" : service.first(value)).toList();
    }

    @Handler
    public String helperCalls(String value) {
        return service.first(second(value));
    }

    @Handler
    public String helperBranch(String value, Boolean flag) {
        return service.first(choose(value, flag));
    }

    @Handler
    public String collaboratorCalls(String value) {
        return service.first(presenter.reaching(service, value));
    }

    @Handler
    public String collaboratorDeeper(String value) {
        return presenter.deeper(service, value);
    }

    @Handler
    public String helperLambdaBranch(List<@Nullable String> values) {
        return service.first(String.join(",", nonNull(values)));
    }

    private static String stripped(String value) {
        return value.strip();
    }

    private static List<String> nonNull(List<@Nullable String> values) {
        return values.stream().map(value -> value == null ? "" : value.strip()).toList();
    }

    private String second(String value) {
        return service.second(value);
    }

    private static String choose(String value, Boolean flag) {
        return Boolean.TRUE.equals(flag) ? value : "";
    }
}
