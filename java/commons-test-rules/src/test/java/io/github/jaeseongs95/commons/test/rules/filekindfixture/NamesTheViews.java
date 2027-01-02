// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.filekindfixture;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.function.Function;
import java.util.stream.Stream;

/** Sample of the rule about file system kinds: names the view of each kind of file system as the argument of getFileAttributeView. */
public final class NamesTheViews implements Function<Path, Stream<String>> {

    @Override
    public Stream<String> apply(Path path) {
        return Stream.of(PosixFileAttributeView.class, AclFileAttributeView.class, DosFileAttributeView.class)
                .flatMap(kind -> Stream.ofNullable(Files.getFileAttributeView(path, kind))).map(FileAttributeView::name);
    }
}
