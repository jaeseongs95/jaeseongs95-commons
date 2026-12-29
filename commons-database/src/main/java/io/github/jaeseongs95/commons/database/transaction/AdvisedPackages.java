// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.util.List;

/**
 * The classes around whose methods a repository's failure is given its {@code DatabaseException} reason. The application registers one as a bean beside
 * {@link DatabaseTransactionConfiguration}. Each entry is the beginning of a class name, so a package is written with its closing dot ({@code com.example.store.}).
 *
 * @param repositoryPackages where the {@code @Repository} classes are whose public methods are advised
 * @param servicePackages where the {@code @Repository} and {@code @Service} classes are whose methods that are not private are advised (classes that call their
 *     repositories themselves)
 */
public record AdvisedPackages(List<String> repositoryPackages, List<String> servicePackages) {
    /** Defensively copies the configured package prefix lists. */
    public AdvisedPackages {
        repositoryPackages = List.copyOf(repositoryPackages);
        servicePackages = List.copyOf(servicePackages);
    }
}
