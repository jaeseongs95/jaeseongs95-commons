// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.util.List;
import java.util.Set;

import io.github.jaeseongs95.commons.javasource.JavaSourceFile;
import io.github.jaeseongs95.commons.javasource.JavaTestFinder;

/** Finds the test of a source file without compiling it. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        String source = "package sample; class SampleTest { @Test void adds() {} void helper() {} }";
        JavaTestFinder finder = new JavaTestFinder(List.of(JavaSourceFile.parse(source, "sample/SampleTest.java")),
                new JavaTestFinder.TestMarks(Set.of("Test"), Set.of("Disabled"), Set.of()));
        System.out.println("e2e.tests=" + finder.tests().stream().map(JavaTestFinder.JavaTest::name).toList());
    }
}
