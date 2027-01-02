// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import java.util.Comparator;
import java.util.List;

/**
 * The code that a rule looks at and which of it is the code of the build: the classes of the packages (with those below). A
 * package that has no class below it is refused, so that a mistyped name cannot turn a rule into one that finds nothing.
 *
 * @param classes  every class that the rules read, those of the build and any others
 * @param packages the packages of the own classes, at least one
 */
public record OwnCode(JavaClasses classes, List<String> packages) {

    /**
     * Checks the packages against the classes.
     *
     * @throws IllegalArgumentException when no package is given, or one is empty, ends with a dot or has no class below it
     */
    public OwnCode {
        packages = List.copyOf(packages);
        if (packages.isEmpty()) {
            throw new IllegalArgumentException("no package of the own classes");
        }
        for (String own : packages) {
            if (own.isEmpty() || own.endsWith(".")) {
                throw new IllegalArgumentException("not the name of a package: '" + own + "'");
            }
            if (classes.stream().noneMatch(type -> type.getName().startsWith(own + "."))) {
                throw new IllegalArgumentException("no class below the package " + own);
            }
        }
    }

    /**
     * The code with the packages of the own classes.
     *
     * @param classes  every class that the rules read
     * @param packages the packages of the own classes, at least one
     * @return the code
     * @throws IllegalArgumentException when no package is given, or one is empty, ends with a dot or has no class below it
     */
    public static OwnCode of(JavaClasses classes, String... packages) {
        return new OwnCode(classes, List.of(packages));
    }

    /** Whether the class of the binary name is one of the own classes. */
    boolean owns(String className) {
        return packages.stream().anyMatch(own -> className.startsWith(own + "."));
    }

    /**
     * The program that the class belongs to: the package directly below the own package that holds it, or that own package
     * itself; for a class of no own package its package.
     */
    String program(JavaClass type) {
        String name = type.getPackageName();
        return packages.stream().filter(own -> name.startsWith(own + "."))
                .max(Comparator.comparingInt(String::length))
                .map(own -> name.indexOf('.', own.length() + 1))
                .filter(end -> end >= 0)
                .map(end -> name.substring(0, end))
                .orElse(name);
    }
}
