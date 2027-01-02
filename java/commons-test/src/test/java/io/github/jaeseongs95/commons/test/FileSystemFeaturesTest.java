// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The conditions that {@code @EnabledIf} names must exist, and a feature answers what the file system really does. */
@Timeout(300)
@VeridgerKind("UNIT")
class FileSystemFeaturesTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0786")
    void everyConditionNamesAPublicStaticQuestionOfThisClassThatCanBeAsked() throws IllegalAccessException, NoSuchMethodException, InvocationTargetException {
        List<String> named = new ArrayList<>();
        for (Field field : FileSystemFeatures.class.getFields()) {
            String condition = (String) field.get(null);
            String[] parts = condition.split("#", -1);
            assertEquals(FileSystemFeatures.class.getName(), parts[0], field.getName());
            Method question = FileSystemFeatures.class.getMethod(parts[1]);
            assertTrue(Modifier.isStatic(question.getModifiers()), condition);
            assertEquals(boolean.class, question.getReturnType(), condition);
            question.invoke(null);
            named.add(parts[1]);
        }
        assertEquals(named.size(), named.stream().distinct().count(), "no two conditions ask the same question: " + named);
        assertFalse(named.isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0787")
    void theNameAndPermissionFeaturesAgreeWithWhatTheFileSystemDoes() throws IOException {
        Path file = Files.createFile(work.resolve("name"));

        assertEquals(FileSystemFeatures.foldsCase(), taken(work.resolve("NAME")), "another letter case is the same entry");
        assertEquals(FileSystemFeatures.win32Names(), Files.exists(work.resolve("name.")), "a trailing dot names the same file");
        assertEquals(FileSystemFeatures.posix(), Files.getFileAttributeView(file, PosixFileAttributeView.class) != null);
    }

    /** Whether making the file is refused because one of that name is there. */
    private static boolean taken(Path path) throws IOException {
        try {
            Files.createFile(path);
            Files.delete(path);
            return false;
        } catch (FileAlreadyExistsException there) {
            return true;
        }
    }
}
