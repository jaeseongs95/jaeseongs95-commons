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

    // TODO-CASE a tag without a digest is found in every place of a Dockerfile and a compose file, and a digest or a required variable is not
    @Test
    void everyMovingTagIsFound(@TempDir Path dir) throws IOException {
        Path dockerfile = Files.writeString(dir.resolve("Dockerfile"), "# syntax=docker/dockerfile:1\nARG JRE_IMAGE=a:1\n"
                + "FROM ${JRE_IMAGE} AS builder\nFROM --platform=linux/amd64 b:2 AS other\nFROM builder\nFROM c:3" + DIGEST + "\n");
        assertThat(images(dockerfile)).containsExactly("docker/dockerfile:1", "a:1", "b:2");

        List<String> moving = List.of("a:latest", "${A:-a:1}", "${A}", "a:1@sha256:short");
        assertThat(images(composeOf(dir.resolve("moving.yaml"), moving))).isEqualTo(moving);
        assertThat(images(composeOf(dir.resolve("fixed.yaml"), List.of("a:1" + DIGEST, "${A:-a:1" + DIGEST + "}", "${A:?set A}"))))
                .isEmpty();
    }

    // TODO-CASE an image key whose value is on a later line is reported with its line
    @Test
    void anImageOnALaterLineIsReported(@TempDir Path dir) throws IOException {
        Path compose = Files.writeString(dir.resolve("compose.yaml"),
                "services:\n  a:\n    image:\n      db:18\n  b:\n    \"image\": # why\n      cache:7\n  c:\n    image_name:\n");

        assertThat(ImageRules.unpinned(List.of(compose))).containsExactly(compose + ":3: image: has no value on its line",
                compose + ":6: image: has no value on its line");
    }

    /** A Compose file with one service per image. */
    private static Path composeOf(Path file, List<String> images) throws IOException {
        StringBuilder text = new StringBuilder("services:\n");
        for (int i = 0; i < images.size(); i++) {
            text.append("  s").append(i).append(":\n    image: ").append(images.get(i)).append('\n');
        }
        return Files.writeString(file, text);
    }

    /** The images that the rule reports, without the file and the line. */
    private static List<String> images(Path file) {
        return ImageRules.unpinned(List.of(file)).stream().map(problem -> problem.substring(problem.lastIndexOf(": ") + 2)).toList();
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

        MessageArguments.Codes<Code> codes = new MessageArguments.Codes<>(Code.class, sentences::get);
        // the factory of the sample takes the code and then the arguments one by one, which is the form that is counted
        assertThat(Failure.of(Code.NOT_FOUND, "x")).hasMessage("NOT_FOUND [x]");

        MessageArguments.Result result = MessageArguments.check(List.of(dir), Failure.class, codes);

        assertThat(result.places()).isEqualTo(2);
        assertThat(result.tooFew()).containsExactly(
                dir.resolve("Sample.java").toString().replace('\\', '/') + ":6 LIMIT shows 2 argument(s) and gets 1");
        assertThatThrownBy(() -> MessageArguments.check(List.of(), Failure.class, codes)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MessageArguments.check(List.of(dir), Failure.class)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The codes of the second sample: one enum for errors and one for the reasons of a refused field. */
    private enum ConflictCode {
        CONCURRENT_MODIFICATION
    }

    private enum ValidationReason {
        MUST_MATCH, UNKNOWN_VALUE
    }

    private static final class ValidationException extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        private ValidationException(String message) {
            super(message);
        }

        public static ValidationException invalid(String field, ValidationReason reason, Object... arguments) {
            return new ValidationException(field + " " + reason + " " + Arrays.toString(arguments));
        }
    }

    // TODO-CASE several enums are checked in one pass, every place is counted, and a cause or a list of allowed values is no argument
    @Test
    void severalCodesAreCountedInOnePass(@TempDir Path dir) throws IOException {
        Path written = Files.writeString(dir.resolve("Written.java"), """
                class Written {
                    void run(String raw) {
                        new ConflictException(ConflictCode.CONCURRENT_MODIFICATION, List.of("project"));
                        new ConflictException(ConflictCode.CONCURRENT_MODIFICATION, java.util.List.of("project", "p1"), cause);
                        new ConflictException(ConflictCode.CONCURRENT_MODIFICATION, madeElsewhere);
                        new ValidationIssue("a", ValidationReason.MUST_MATCH, List.of());
                        ValidationException.invalid("a", ValidationReason.MUST_MATCH);
                        ValidationException.invalid("a", ValidationReason.MUST_MATCH, raw);
                        ValidationException.invalid("a", ValidationReason.UNKNOWN_VALUE, List.of("x"));
                        try {
                            parse(raw);
                        } catch (RuntimeException e) {
                            ValidationException.invalid("a", ValidationReason.MUST_MATCH, e);
                            ValidationException.invalid("a", ValidationReason.MUST_MATCH, e, "a form");
                        }
                    }
                }
                """);
        Map<ConflictCode, String> errors = Map.of(ConflictCode.CONCURRENT_MODIFICATION, "{0} {1} was changed");
        Map<ValidationReason, String> reasons = Map.of(ValidationReason.MUST_MATCH, "must match {0}", ValidationReason.UNKNOWN_VALUE,
                "is none of {0}");
        MessageArguments.Codes<?>[] codes = {new MessageArguments.Codes<>(ConflictCode.class, errors::get),
                new MessageArguments.Codes<>(ValidationReason.class, reasons::get)};
        // the factory of the sample takes the field, the code and then the arguments one by one, which is the form that is counted
        assertThat(ValidationException.invalid("a", ValidationReason.MUST_MATCH, "x")).hasMessage("a MUST_MATCH [x]");

        MessageArguments.Result result = MessageArguments.check(List.of(dir), ValidationException.class, codes);

        assertThat(result.places()).isEqualTo(8);
        assertThat(result.tooFew()).extracting(place -> place.substring(place.lastIndexOf(':'))).containsExactly(
                ":3 CONCURRENT_MODIFICATION shows 2 argument(s) and gets 1", ":6 MUST_MATCH shows 1 argument(s) and gets 0",
                ":7 MUST_MATCH shows 1 argument(s) and gets 0", ":9 UNKNOWN_VALUE shows 1 argument(s) and gets 0",
                ":13 MUST_MATCH shows 1 argument(s) and gets 0");

        Files.writeString(written, "class Written { void run( }");
        assertThatThrownBy(() -> MessageArguments.check(List.of(dir), ValidationException.class, codes))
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
