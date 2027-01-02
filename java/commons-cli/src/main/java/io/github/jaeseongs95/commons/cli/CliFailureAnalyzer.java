// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * The standard path of Boot that reports a refusal as its message (and, for a usage error, the usage text) instead of a stack trace. A program registers it in its
 * {@code META-INF/spring.factories}; this module registers nothing. The translator is looked up only when a refusal occurs, so an unrelated failed start is never affected.
 *
 * <p>The analyzer is no bean: Boot makes it when the start has already failed and offers a {@link BeanFactory} as the only thing its constructor can take, so the translator can only
 * be looked up.
 */
@RequiredArgsConstructor
public class CliFailureAnalyzer extends AbstractFailureAnalyzer<CliException> {

    /** The factory of the failed application. */
    private final BeanFactory beanFactory;

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, CliException cause) {
        CliErrorTranslator.Report report = beanFactory.getBean(CliErrorTranslator.class).translate(cause);
        return new FailureAnalysis(report.description(), report.action(), cause);
    }
}
