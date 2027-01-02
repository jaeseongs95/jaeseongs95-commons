// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Class-name prefix configuration identifying the beans around whose methods a repository failure is
 * mapped to its {@code DatabaseException} reason. An application may register one as a bean beside
 * {@link DatabaseTransactionConfiguration}, or pass one to
 * {@link DatabaseTransactionSupport#errorTranslationAdvisor}. Each entry is the beginning of a
 * class name, so a package prefix is written with its trailing dot ({@code com.example.repo.}).
 *
 * @param repositoryPackages prefixes of {@code @Repository} classes whose public methods are advised
 * @param servicePackages prefixes of {@code @Repository} and {@code @Service} classes whose
 *     non-private methods are advised
 */
public record AdvisedPackages(List<String> repositoryPackages, List<String> servicePackages) {
    /** Empty configuration that matches no classes and makes the error-translation advisor a no-op. */
    public static final AdvisedPackages EMPTY = new AdvisedPackages(List.of(), List.of());

    /**
     * Validates and defensively copies both package prefix lists.
     *
     * @throws IllegalArgumentException if either list or any prefix entry is {@code null}, empty,
     *     or blank
     */
    public AdvisedPackages {
        repositoryPackages = copyValidated(repositoryPackages, "repositoryPackages");
        servicePackages = copyValidated(servicePackages, "servicePackages");
    }

    private static List<String> copyValidated(@Nullable List<? extends @Nullable String> prefixes, String name) {
        if (prefixes == null) {
            throw new IllegalArgumentException(name + " must not be null.");
        }
        List<String> copy = new ArrayList<>(prefixes.size());
        for (String prefix : prefixes) {
            if (prefix == null || prefix.isBlank()) {
                throw new IllegalArgumentException(name + " must not contain null or blank prefixes.");
            }
            copy.add(prefix);
        }
        return List.copyOf(copy);
    }
}
