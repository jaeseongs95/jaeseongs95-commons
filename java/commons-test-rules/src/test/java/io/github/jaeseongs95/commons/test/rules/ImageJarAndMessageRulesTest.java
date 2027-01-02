// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Serial;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules of images, jars and the arguments of error messages. */
@VeridgerKind("UNIT")
class ImageJarAndMessageRulesTest {

    private static final String DIGEST = "@sha256:" + "0123456789abcdef".repeat(4);

    // TODO-CASE an image without a digest is found in a Dockerfile and a compose file; stages, scratch and variables are not
    @Test
    void imagesArePinnedByDigest(@TempDir Path dir) throws IOException {
        Path dockerfile = Files.writeString(dir.resolve("Dockerfile"), """
                FROM base:1%1$s AS build
                FROM build AS test
                FROM scratch
                FROM other:2
                """.formatted(DIGEST));
        Path compose = Files.writeString(dir.resolve("compose.yaml"), """
                services:
                  a:
                    image: db:18%1$s
                  b:
                    image: ${IMAGE:?set it}
                  c:
                    image: ${IMAGE:-cache:7}
                  d:
                    image: ${IMAGE:-cache:7%1$s}
                """.formatted(DIGEST));

        assertThat(ImageRules.unpinned(List.of(dockerfile, compose)))
                .containsExactly(dockerfile + ":4: other:2", compose + ":7: ${IMAGE:-cache:7}");
        assertThatThrownBy(() -> ImageRules.unpinned(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ImageRules.unpinned(List.of(Files.writeString(dir.resolve("a.txt"), "FROM x"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a driver service, a driver package and a driver class are found in a jar and in a jar inside it
    @Test
    void aJdbcDriverIsFoundInAJar(@TempDir Path dir) throws IOException {
        Map<String, byte[]> driver = Map.of("META-INF/services/java.sql.Driver", "x.Driver".getBytes(StandardCharsets.UTF_8),
                "org/postgresql/Driver.class", bytes(ImageJarAndMessageRulesTest.class),
                "x/Own.class", bytes(PlantedDriver.class));
        Path jar = jar(dir.resolve("with.jar"), driver);
        Path nested = jar(dir.resolve("outer.jar"), Map.of("lib/inner.jar", Files.readAllBytes(jar)));
        Path clean = jar(dir.resolve("clean.jar"), Map.of("x/A.class", bytes(ImageJarAndMessageRulesTest.class)));

        assertThat(JarRules.jdbcDrivers(jar)).hasSize(3);
        assertThat(JarRules.jdbcDrivers(nested)).hasSize(3).allMatch(problem -> problem.startsWith("lib/inner.jar!"));
        assertThat(JarRules.jdbcDrivers(clean)).isEmpty();
        assertThatThrownBy(() -> JarRules.jdbcDrivers(jar(dir.resolve("empty.jar"), Map.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** A driver, only as the shape of one. */
    abstract static class PlantedDriver implements java.sql.Driver {
    }

    /** The codes of the samples. */
    private enum Code {
        NOT_FOUND, LIMIT, OTHER
    }

    private static final class Failure extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        private Failure(String message) {
            super(message);
        }

        public static Failure of(Code code, Object... arguments) {
            return new Failure(code + " " + Arrays.toString(arguments));
        }
    }

    // TODO-CASE a thrown error whose arguments do not match its sentence is found and a matching one is not
    @Test
    void anErrorGetsTheArgumentsItsSentenceShows(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("Sample.java"), """
                class Sample {
                    void run(String id) {
                        throw Failure.of(Code.NOT_FOUND, id);
                    }
                    void wrong(String id) {
                        throw new Failure(Code.LIMIT, List.of(id));
                    }
                    void skipped() {
                        throw Failure.of(Code.OTHER, 1, 2, 3);
                    }
                }
                """);
        Map<Code, String> sentences = Map.of(Code.NOT_FOUND, "{0} is not there", Code.LIMIT, "{0} is over {1}");

        assertThat(MessageArguments.problems(List.of(dir), Failure.class, Code.class, sentences::get))
                .containsExactly(dir.resolve("Sample.java") + ":6 LIMIT shows 2 argument(s) and gets 1");
        assertThatThrownBy(() -> MessageArguments.problems(List.of(), Failure.class, Code.class, sentences::get))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] bytes(Class<?> type) {
        String name = type.getName().substring(type.getName().lastIndexOf('.') + 1) + ".class";
        try (InputStream in = Objects.requireNonNull(type.getResourceAsStream(name), name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path jar(Path file, Map<String, byte[]> entries) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return file;
    }
}
