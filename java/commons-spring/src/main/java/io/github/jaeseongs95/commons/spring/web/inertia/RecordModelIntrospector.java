// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import java.io.Serial;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import org.springframework.util.ClassUtils;

import tools.jackson.databind.PropertyName;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.Annotated;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.JacksonAnnotationIntrospector;

/**
 * What a page may read of a record of the model: every component, also one that other responses leave out with {@code @JsonIgnore}, and what the record derives from its
 * components with a public method without parameters, so that a rule stays in one place. Of the derived values only plain ones are taken (a flag, a number, a text, a
 * constant of an enum): a derived record or list could lead back to the record it came from. A member whose name matches the hidden pattern, such as the hash of a secret,
 * is never written.
 */
public final class RecordModelIntrospector extends JacksonAnnotationIntrospector {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String modelPackagePrefix;
    private final Pattern hidden;

    /**
     * An introspector for the records of a model.
     *
     * @param modelPackagePrefix the start of the names of the model's classes, such as {@code com.example.}
     * @param hidden matches the whole name of a member that stays on the server
     */
    public RecordModelIntrospector(String modelPackagePrefix, Pattern hidden) {
        this.modelPackagePrefix = Objects.requireNonNull(modelPackagePrefix, "modelPackagePrefix");
        this.hidden = Objects.requireNonNull(hidden, "hidden");
    }

    @Override
    public boolean hasIgnoreMarker(MapperConfig<?> config, AnnotatedMember member) {
        return hidden.matcher(member.getName()).matches() || !isModel(member.getDeclaringClass()) && super.hasIgnoreMarker(config, member);
    }

    @Override
    public @Nullable PropertyName findNameForSerialization(MapperConfig<?> config, Annotated member) {
        return member.getAnnotated() instanceof Method method && derives(method) ? PropertyName.construct(method.getName())
                : super.findNameForSerialization(config, member);
    }

    // the name of the method itself: as a getter, isText() would take the place of a component "text"
    @Override
    public @Nullable String findImplicitPropertyName(MapperConfig<?> config, AnnotatedMember member) {
        return member.getAnnotated() instanceof Method method && derives(method) ? method.getName() : super.findImplicitPropertyName(config, member);
    }

    private boolean isModel(Class<?> type) {
        return type.isRecord() && type.getName().startsWith(modelPackagePrefix);
    }

    private boolean derives(Method method) {
        Class<?> owner = method.getDeclaringClass();
        return isModel(owner) && !Modifier.isStatic(method.getModifiers()) && Modifier.isPublic(method.getModifiers())
                && method.getParameterCount() == 0 && plain(method.getReturnType())
                && !"toString".equals(method.getName()) && !"hashCode".equals(method.getName())
                && Arrays.stream(owner.getRecordComponents()).noneMatch(component -> Objects.equals(component.getName(), method.getName()));
    }

    private static boolean plain(Class<?> type) {
        return type == String.class || type == BigDecimal.class || type.isEnum() || ClassUtils.isPrimitiveOrWrapper(type) && type != void.class;
    }
}
