// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/** The source files that a report of a tool names, such as a coverage report: a name that the report holds, never one that a person typed. */
public final class ReportSources {

    private ReportSources() {
    }

    /**
     * The one form of a source file that {@code report} names. A name relative to the folder the tool ran in is the file of that name in the nearest folder above the report that has
     * one, so {@code src/index.js} of two packages are two files; without such a file it is the name itself.
     *
     * <p>Every name, also an absolute one, comes back in one form (no {@code .} steps, no {@code ..} step that can be taken, {@code /} between the parts), so that reports that write one
     * file in different ways name it once. The form is made from the text: an absolute name is not looked up, as it may lead to another computer. A name that is no path of the file
     * system of the report comes back as it is.
     *
     * @param report the absolute path of the report
     * @param name the name as the report holds it
     * @return the name in its one form
     */
    public static String placed(Path report, String name) {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(name, "name");
        Path source;
        try {
            source = report.getFileSystem().getPath(name).normalize();
        } catch (InvalidPathException noPath) {
            return name;
        }
        if (source.getRoot() == null) {
            for (Path folder = report.getParent(); folder != null; folder = folder.getParent()) {
                Path candidate = folder.resolve(source).normalize();
                if (Files.isRegularFile(candidate)) {
                    return written(candidate);
                }
            }
        }
        return written(source);
    }

    private static String written(Path path) {
        return path.toString().replace(path.getFileSystem().getSeparator(), "/");
    }
}
