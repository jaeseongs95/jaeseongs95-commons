// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.repository.Repository;
import org.springframework.validation.annotation.Validated;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.validation.beanvalidation.MethodValidationPostProcessor;
import org.veridger.adapter.junit5.VeridgerKind;

/** A constraint that nothing runs is found. */
@VeridgerKind("UNIT")
class ValidatedBeansTest {
    private static final String PACKAGE = ValidatedBeansTest.class.getPackageName();

    record Item(@NotBlank String name) {
    }

    @Validated
    static class Checked {
        public void save(@Valid Item item) {
        }

        public void saveAll(List<@Valid Item> items) {
        }

        public void rename(@NotBlank String name) {
        }
    }

    static class Unadvised {
        public void rename(@NotBlank String name) {
        }
    }

    static class Unmarked {
        public void save(Item item) {
        }

        public void saveAll(List<Item> items) {
        }
    }

    static class StoredItems implements Repository<Object, Object> {
        public void save(Item item) {
        }
    }

    static class Free {
        public void take(String text) {
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Validation {
        @Bean
        static LocalValidatorFactoryBean validator() {
            return new LocalValidatorFactoryBean();
        }

        @Bean
        static MethodValidationPostProcessor methodValidation() {
            return new MethodValidationPostProcessor();
        }
    }

    private static AnnotationConfigApplicationContext context(Class<?>... beans) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.register(Validation.class);
        context.register(beans);
        context.refresh();
        return context;
    }

    // TODO-CASE Marked parameters of advised beans pass and are counted, and the aggregate of a repository needs no mark.
    @Test
    void runConstraintsAreCounted() {
        try (AnnotationConfigApplicationContext context = context(Checked.class, StoredItems.class, Free.class)) {
            assertEquals(3, ValidatedBeans.assertConstraintsRun(context, PACKAGE));
        }
    }

    // TODO-CASE A constraint on a bean that no method validation advises, and constraints of a type whose parameter is not marked, are reported.
    @Test
    void constraintsThatAreNotRunAreReported() {
        try (AnnotationConfigApplicationContext context = context(Checked.class, Unadvised.class, Unmarked.class)) {
            String report = assertThrows(AssertionError.class, () -> ValidatedBeans.assertConstraintsRun(context, PACKAGE)).getMessage();

            assertTrue(report.contains("Unadvised.rename") && report.contains("not advised"), report);
            assertTrue(report.contains("Unmarked.save(") && report.contains("Unmarked.saveAll("), report);
            assertEquals(4, report.lines().count(), report);
        }
    }

    // TODO-CASE A package with no constrained parameter does not pass the check.
    @Test
    void nothingToCheckFails() {
        try (AnnotationConfigApplicationContext context = context(Checked.class, Free.class)) {
            assertThrows(AssertionError.class, () -> ValidatedBeans.assertConstraintsRun(context, "no.such.package"));
        }
    }

    // TODO-CASE An advice of the application that runs the validation counts when it is named.
    @Test
    void theAdviceOfTheApplicationCanBeNamed() {
        ProxyFactory factory = new ProxyFactory(new Unadvised());
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) MethodInvocation::proceed);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(Validation.class);
            context.registerBean(Unadvised.class, () -> (Unadvised) factory.getProxy());
            context.refresh();

            assertThrows(AssertionError.class, () -> ValidatedBeans.assertConstraintsRun(context, PACKAGE));
            assertEquals(1, ValidatedBeans.assertConstraintsRun(context, PACKAGE, advice -> advice instanceof MethodInterceptor));
        }
    }
}
