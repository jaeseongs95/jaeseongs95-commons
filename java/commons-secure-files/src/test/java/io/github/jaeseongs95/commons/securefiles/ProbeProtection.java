// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.function.Predicate;

import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;

/** A protection of a test: it answers as another one does, except on the paths a test picks. */
class ProbeProtection implements PathProtection {

    private final PathProtection real;

    ProbeProtection(PathProtection real) {
        this.real = real;
    }

    /** Settling a new path that {@code where} accepts leaves it exposed. */
    static PathProtection exposedWhenNew(Predicate<Path> where) {
        return new ProbeProtection(new FileProtection.Unprotected()) {
            @Override
            public Settlement settleNew(Path justMade) throws IOException {
                if (where.test(justMade)) {
                    throw new ExposedPathException(justMade, List.of(new Exposure.WrongKind(false)));
                }
                return super.settleNew(justMade);
            }
        };
    }

    /** Looking at a path that {@code where} accepts finds it exposed. */
    static PathProtection exposedWhenSeen(Predicate<Path> where) {
        return new ProbeProtection(new FileProtection.Unprotected()) {
            @Override
            public List<Exposure> inspect(Path path, boolean directory) throws IOException {
                return where.test(path) ? List.of(new Exposure.WrongKind(directory)) : super.inspect(path, directory);
            }
        };
    }

    @Override
    public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
        return real.creation(path, directory);
    }

    @Override
    public List<Exposure> inspect(Path path, boolean directory) throws IOException {
        return real.inspect(path, directory);
    }

    @Override
    public Settlement repair(Path path, boolean directory) throws IOException {
        return real.repair(path, directory);
    }

    @Override
    public Settlement enforce(Path path, boolean directory) throws IOException {
        return real.enforce(path, directory);
    }

    @Override
    public Settlement settleNew(Path justMade) throws IOException {
        return real.settleNew(justMade);
    }

    @Override
    public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
        return real.settleNewKeepingOwner(justMade);
    }
}
