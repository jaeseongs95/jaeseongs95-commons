// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.StreamSupport;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

/** The path of a violation in the names that the sender of the value knows. */
public final class PropertyPaths {
    private PropertyPaths() {
    }

    /**
     * The names of the property nodes of the violation, joined by {@code .}; the nodes of methods, containers and objects are left out, and so are the indexes and keys of
     * their elements. The constraint of a parameter that is a single value has no property, so its path is the name of the parameter. A constraint of a whole object that
     * was validated itself has the empty path. {@link Between#path()} is not read here.
     *
     * @param violation the violation
     * @param name turns the name of a property or parameter into the one the sender knows, such as its snake case
     * @return the path
     */
    public static String of(ConstraintViolation<?> violation, UnaryOperator<String> name) {
        List<Path.Node> nodes = StreamSupport.stream(violation.getPropertyPath().spliterator(), false).toList();
        ElementKind named = nodes.stream().anyMatch(node -> node.getKind() == ElementKind.PROPERTY) ? ElementKind.PROPERTY : ElementKind.PARAMETER;
        StringBuilder path = new StringBuilder();
        for (Path.Node node : nodes) {
            String part = node.getName();
            if (node.getKind() == named && part != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(name.apply(part));
            }
        }
        return path.toString();
    }
}
