// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanInitializationException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

/**
 * Fails the start of the application for a method that says {@code @Transactional} and would run without a transaction: a method that is not public, of a bean that no class based
 * proxy wraps (an interface proxy passes only the interface's methods), and a private or static method of any bean. Which proxies an application uses stays its choice.
 */
final class TransactionalVisibilityCheck implements BeanPostProcessor, Ordered {
    private static final String JAKARTA = "jakarta.transaction.Transactional";

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        Class<?> type = ClassUtils.getUserClass(AopUtils.getTargetClass(bean));
        List<String> ignored = new ArrayList<>();
        ReflectionUtils.doWithMethods(type, method -> ignored.add(type.getName() + "." + method.getName()),
                method -> !method.isBridge() && !method.isSynthetic() && isIgnored(method, bean));
        if (!ignored.isEmpty()) {
            throw new BeanInitializationException("These @Transactional methods of the bean " + beanName + " would run without a transaction: " + String.join(", ", ignored)
                    + ". A private or static method is never intercepted, and an interface proxy passes only the methods of its interfaces: make the method public on an"
                    + " interface, or use class based proxies (spring.aop.proxy-target-class).");
        }
        return bean;
    }

    private static boolean isIgnored(Method method, Object bean) {
        int modifiers = method.getModifiers();
        if (Modifier.isPublic(modifiers) && !Modifier.isStatic(modifiers)) {
            return false;
        }
        MergedAnnotations annotations = MergedAnnotations.from(method, SearchStrategy.TYPE_HIERARCHY);
        if (!annotations.isPresent(Transactional.class) && !annotations.isPresent(JAKARTA)) {
            return false;
        }
        return Modifier.isPrivate(modifiers) || Modifier.isStatic(modifiers) || !AopUtils.isCglibProxy(bean);
    }

    /** After the proxies are made. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
