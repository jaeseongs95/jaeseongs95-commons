// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** A {@link PathProtection} that is chosen at its first use ({@link PathProtection#lazy}). */
final class LazyPathProtection implements PathProtection {

    private final Choice choice;
    private @Nullable PathProtection chosen;

    LazyPathProtection(Choice choice) {
        this.choice = Objects.requireNonNull(choice, "choice");
    }

    private synchronized PathProtection chosen() throws IOException {
        PathProtection protection = chosen;
        if (protection == null) {
            protection = Objects.requireNonNull(choice.choose(), "the chosen protection");
            chosen = protection;
        }
        return protection;
    }

    @Override
    public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
        return chosen().creation(path, directory);
    }

    @Override
    public List<Exposure> inspect(Path path, boolean directory) throws IOException {
        return chosen().inspect(path, directory);
    }

    @Override
    public Settlement repair(Path path, boolean directory) throws IOException {
        return chosen().repair(path, directory);
    }

    @Override
    public Settlement enforce(Path path, boolean directory) throws IOException {
        return chosen().enforce(path, directory);
    }

    @Override
    public Settlement settleNew(Path justMade) throws IOException {
        return chosen().settleNew(justMade);
    }

    @Override
    public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
        return chosen().settleNewKeepingOwner(justMade);
    }
}
