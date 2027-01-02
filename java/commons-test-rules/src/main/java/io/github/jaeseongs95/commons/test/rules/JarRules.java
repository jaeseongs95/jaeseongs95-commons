// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Rules of what a built jar carries. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JarRules {

    /** The packages in which the JDBC drivers of the database products live. */
    private static final Pattern DRIVER_PACKAGE = Pattern.compile("(org/postgresql|org/h2|com/mysql|org/mariadb|oracle/jdbc"
            + "|com/microsoft/sqlserver|org/sqlite|org/apache/derby|org/hsqldb|com/ibm/db2)/.*");
    /** The folders of a jar in front of the path of a class. */
    private static final Pattern CLASS_FOLDER = Pattern.compile("^(?:BOOT-INF/classes/|WEB-INF/classes/|META-INF/versions/\\d+/)+");
    private static final String SERVICE_FILE = "META-INF/services/java.sql.Driver";

    /**
     * The places in a jar and in the jars nested in it that hold a JDBC driver: the service file of {@code java.sql.Driver}, a
     * class that implements that interface itself (read with the class file API of the JDK, whatever its name) and a file in the
     * package of a known driver.
     *
     * @param jar the jar file
     * @return one text per place, as {@code entry: what}, where an entry of a nested jar follows it after {@code !}
     * @throws IllegalArgumentException when the file holds no entry, or a class file in it cannot be read
     * @throws UncheckedIOException     when the file cannot be read
     */
    public static List<String> jdbcDrivers(Path jar) {
        List<String> problems = new ArrayList<>();
        try (InputStream file = Files.newInputStream(jar)) {
            if (look("", new ZipInputStream(file), problems) == 0) {
                throw new IllegalArgumentException("no entry in " + jar);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return problems;
    }

    /** Looks at every entry of one jar and answers how many there were. */
    private static int look(String prefix, ZipInputStream entries, List<String> problems) throws IOException {
        int seen = 0;
        for (ZipEntry entry = entries.getNextEntry(); entry != null; entry = entries.getNextEntry()) {
            seen++;
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            String shown = prefix + name;
            byte[] content = entries.readAllBytes();
            if (name.endsWith(".jar")) {
                look(shown + "!", new ZipInputStream(new ByteArrayInputStream(content)), problems);
                continue;
            }
            String path = CLASS_FOLDER.matcher(name).replaceFirst("");
            if (SERVICE_FILE.equals(path)) {
                problems.add(shown + ": names a JDBC driver");
            }
            if (DRIVER_PACKAGE.matcher(path).matches()) {
                problems.add(shown + ": is in the package of a JDBC driver");
            }
            if (name.endsWith(".class") && ClassFile.of().parse(content).interfaces().stream()
                    .anyMatch(type -> "java/sql/Driver".equals(type.asInternalName()))) {
                problems.add(shown + ": implements java.sql.Driver");
            }
        }
        return seen;
    }
}
