// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import jakarta.validation.Constraint;
import jakarta.validation.Valid;
import jakarta.validation.Validator;

import org.aopalliance.aop.Advice;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;
import org.springframework.validation.beanvalidation.MethodValidationInterceptor;

/**
 * Checks that the Jakarta Validation constraints declared on the methods of an application's beans are run: a constraint on a parameter does nothing unless the bean is proxied for method
 * validation, and the constraints of a parameter's type do nothing unless the parameter is {@code @Valid}.
 */
public final class ValidatedBeans {

    private static final String REPOSITORY = "org.springframework.data.repository.Repository";

    private ValidatedBeans() {
    }

    /**
     * As {@link #assertConstraintsRun(ApplicationContext, String, Predicate)} for an application whose validating advice is Spring's {@link MethodValidationInterceptor}.
     *
     * @param context the application
     * @param basePackage the beans of this package and below are checked
     * @return the number of constrained parameters found
     */
    public static int assertConstraintsRun(ApplicationContext context, String basePackage) {
        return assertConstraintsRun(context, basePackage, _ -> false);
    }

    /**
     * Looks at the public methods that the singleton beans of a package declare (for a bean that is generated from an interface, such as a Spring Data repository, those of the interface).
     * A parameter that is {@code @Valid} or carries a constraint needs a bean that is advised by method validation. A parameter whose type, or type argument, has constraints needs one of
     * the two marks, except in a Spring Data repository, whose aggregates are validated when they are converted.
     *
     * @param context the application, with a {@link Validator} bean
     * @param basePackage the beans of this package and below are checked
     * @param validating which further advice of the application runs the method validation
     * @return the number of constrained parameters found, for a test to require that the rule is not vacuous
     * @throws AssertionError if a constraint is not run, or no constrained parameter was found at all
     */
    public static int assertConstraintsRun(ApplicationContext context, String basePackage, Predicate<? super Advice> validating) {
        Validator validator = context.getBean(Validator.class);
        List<String> notRun = new ArrayList<>();
        int constrained = 0;
        for (Object bean : context.getBeansOfType(Object.class, false, true).values()) {
            boolean validated = bean instanceof Advised advised && Arrays.stream(advised.getAdvisors()).map(Advisor::getAdvice)
                    .anyMatch(advice -> advice instanceof MethodValidationInterceptor || validating.test(advice));
            boolean repository = isRepository(bean);
            for (Class<?> type : checkedTypes(bean, basePackage)) {
                for (Method method : type.getDeclaredMethods()) {
                    // a private method is reached through a public one; a bridge repeats the method it leads to
                    if (!Modifier.isPublic(method.getModifiers()) || Modifier.isStatic(method.getModifiers()) || method.isSynthetic()) {
                        continue;
                    }
                    for (Parameter parameter : method.getParameters()) {
                        boolean marked = isMarked(parameter) || elements(parameter).anyMatch(ValidatedBeans::isMarked);
                        boolean holdsRules = validator.getConstraintsForClass(parameter.getType()).isBeanConstrained()
                                || elements(parameter).anyMatch(element -> element.getType() instanceof Class<?> argument
                                        && validator.getConstraintsForClass(argument).isBeanConstrained());
                        if (holdsRules && !marked && !repository) {
                            notRun.add(method + ": " + parameter.getName() + " has constraints and is not @Valid");
                        }
                        if (marked) {
                            constrained++;
                            if (!validated) {
                                notRun.add(method + ": the bean is not advised by method validation");
                            }
                        }
                    }
                }
            }
        }
        if (!notRun.isEmpty()) {
            throw new AssertionError("constraints that are not run:\n" + String.join("\n", notRun));
        }
        if (constrained == 0) {
            throw new AssertionError("no constrained parameter in the beans of " + basePackage);
        }
        return constrained;
    }

    private static List<Class<?>> checkedTypes(Object bean, String basePackage) {
        Class<?> target = ClassUtils.getUserClass(AopUtils.getTargetClass(bean));
        if (within(target, basePackage)) {
            return List.of(target);
        }
        return bean instanceof Advised advised
                ? Arrays.stream(advised.getProxiedInterfaces()).filter(type -> within(type, basePackage)).toList()
                : List.of();
    }

    private static boolean within(Class<?> type, String basePackage) {
        String name = type.getPackageName();
        return name.equals(basePackage) || name.startsWith(basePackage + ".");
    }

    private static boolean isRepository(Object bean) {
        ClassLoader loader = bean.getClass().getClassLoader();
        return ClassUtils.isPresent(REPOSITORY, loader) && ClassUtils.resolveClassName(REPOSITORY, loader).isInstance(bean);
    }

    private static boolean isMarked(AnnotatedElement element) {
        return element.isAnnotationPresent(Valid.class)
                || Arrays.stream(element.getAnnotations()).anyMatch(annotation -> annotation.annotationType().isAnnotationPresent(Constraint.class));
    }

    private static Stream<AnnotatedType> elements(Parameter parameter) {
        return parameter.getAnnotatedType() instanceof AnnotatedParameterizedType generic ? Arrays.stream(generic.getAnnotatedActualTypeArguments()) : Stream.empty();
    }
}
