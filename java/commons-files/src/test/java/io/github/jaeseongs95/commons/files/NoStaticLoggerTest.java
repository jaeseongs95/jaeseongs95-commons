// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** No class of the module makes a logger when it is loaded: a program that starts only to answer must not start a logging system for it. */
@VeridgerKind("UNIT")
class NoStaticLoggerTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0279")
    void noClassKeepsALoggerInAStaticField() throws IOException, URISyntaxException, ClassNotFoundException {
        URI location = FileNames.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        List<String> classes = classNames(Path.of(location));
        assertFalse(classes.isEmpty());
        List<String> kept = new ArrayList<>();
        for (String name : classes) {
            for (Field field : Class.forName(name, false, FileNames.class.getClassLoader()).getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && field.getType() == System.Logger.class) {
                    kept.add(name + "." + field.getName());
                }
            }
        }
        assertEquals(List.of(), kept);
    }

    /** The classes of the package in a class folder or a jar. */
    private static List<String> classNames(Path location) throws IOException {
        if (Files.isDirectory(location)) {
            return in(location);
        }
        try (var jar = java.nio.file.FileSystems.newFileSystem(location)) {
            return in(jar.getPath("/"));
        }
    }

    private static List<String> in(Path root) throws IOException {
        Path folder = root.resolve("io/github/jaeseongs95/commons/files");
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).filter(name -> name.endsWith(".class") && !name.equals("package-info.class"))
                    .map(name -> "io.github.jaeseongs95.commons.files." + name.substring(0, name.length() - ".class".length())).toList();
        }
    }
}
