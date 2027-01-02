// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.function.Consumer;

import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.securefiles.FileProtection;

/** A protection without entries of its own that does something first whenever it creates or inspects a path. */
final class FaultProtection implements PathProtection {

    private final PathProtection plain = new FileProtection.Unprotected();
    private final Consumer<String> creating;
    private final Consumer<String> inspecting;

    FaultProtection(Consumer<String> creating, Consumer<String> inspecting) {
        this.creating = creating;
        this.inspecting = inspecting;
    }

    @Override
    public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
        creating.accept(String.valueOf(path.getFileName()));
        return plain.creation(path, directory);
    }

    @Override
    public List<Exposure> inspect(Path path, boolean directory) throws IOException {
        inspecting.accept(String.valueOf(path.getFileName()));
        return plain.inspect(path, directory);
    }

    @Override
    public Settlement repair(Path path, boolean directory) throws IOException {
        return plain.repair(path, directory);
    }

    @Override
    public Settlement enforce(Path path, boolean directory) throws IOException {
        return plain.enforce(path, directory);
    }

    @Override
    public Settlement settleNew(Path justMade) throws IOException {
        return plain.settleNew(justMade);
    }

    @Override
    public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
        return plain.settleNewKeepingOwner(justMade);
    }
}
