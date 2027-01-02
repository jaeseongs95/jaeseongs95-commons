// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * A secret does not show its value: the text it gives to whatever prints it or holds it is a fixed one.
 * (Jackson and the log line are in commons-json's SecretValueJsonTest, the module that has the JSON mapper.)
 */
@VeridgerKind("UNIT")
class SecretValueTest {
    private static final String TEXT = "hunter2-password-value";

    @Test
    void itsTextIsAFixedTextWithoutTheValue() {
        SecretValue secret = SecretValue.of(TEXT);
        assertEquals("SecretValue[redacted]", secret.toString());
        assertFalse(secret.toString().contains("hunter2"));
        assertFalse(("value: " + secret).contains("hunter2"));
        assertFalse(String.format("%s|%10s|%-30s", secret, secret, secret).contains("hunter2"));
        assertFalse(String.valueOf(secret).contains("hunter2"));
    }

    @Test
    void theValueComesOutOnlyThroughTheExplicitMethodsAndAsACopy() {
        SecretValue secret = SecretValue.of(TEXT);
        char[] chars = secret.reveal();
        assertEquals(TEXT, new String(chars));
        SecretValue.clear(chars);
        assertArrayEquals(new char[TEXT.length()], chars, "the caller clears its copy");
        assertEquals(TEXT, new String(secret.reveal()), "clearing a copy does not change the secret");
        byte[] bytes = secret.revealBytes();
        assertArrayEquals(TEXT.getBytes(StandardCharsets.UTF_8), bytes);
        SecretValue.clear(bytes);
        assertArrayEquals(TEXT.getBytes(StandardCharsets.UTF_8), secret.revealBytes());
        assertEquals(TEXT.length(), secret.length());
    }

    @Test
    void theInputIsCopiedIn() {
        byte[] source = {1, 2, 3, 4};
        SecretValue secret = SecretValue.ofBytes(source);
        source[0] = 9;
        assertArrayEquals(new byte[] {1, 2, 3, 4}, secret.revealBytes());
        assertEquals(4, secret.length());
    }

    @Test
    void aKeyThatIsNoTextIsASecretToo() {
        byte[] key = {(byte) 0xff, (byte) 0xfe, 0, 7};
        assertArrayEquals(key, SecretValue.ofBytes(key).revealBytes());
        assertEquals("SecretValue[redacted]", SecretValue.ofBytes(key).toString());
    }

    @Test
    void textOutsideAsciiSurvivesTheRoundTrip() {
        assertEquals("비밀번호-값", new String(SecretValue.of("비밀번호-값").reveal()));
    }

    @Test
    void equalByContentWithAHashCodeThatTellsOnlyTheLength() {
        assertEquals(SecretValue.of("abc"), SecretValue.of("abc"));
        assertEquals(SecretValue.of("abc"), SecretValue.ofBytes("abc".getBytes(StandardCharsets.UTF_8)));
        assertNotEquals(SecretValue.of("abc"), SecretValue.of("abd"));
        List<Object> plainTexts = List.of("abc");
        assertFalse(plainTexts.contains(SecretValue.of("abc")), "a secret is not equal to its text");
        assertEquals(SecretValue.of("abc").hashCode(), SecretValue.of("xyz").hashCode());
    }

    /** A value that its holder is done with is the JDK's {@link javax.security.auth.Destroyable}: its bytes are zeros afterward, and it cannot be read. */
    @Test
    void aDestroyedSecretHasZeroBytesAndCannotBeRead() throws Exception {
        SecretValue secret = SecretValue.of(TEXT);
        assertFalse(secret.isDestroyed());
        // The only way to see that the value's own bytes were overwritten, and not only that reading is refused, is to look at the field that holds them.
        java.lang.reflect.Field field = SecretValue.class.getDeclaredField("bytes");
        field.setAccessible(true);
        byte[] held = (byte[]) field.get(secret);
        assertFalse(Arrays.equals(new byte[held.length], held), "a live value holds its bytes");

        secret.destroy();

        assertTrue(secret.isDestroyed());
        assertArrayEquals(new byte[TEXT.length()], held, "the value's own bytes are zeros");
        assertThrows(IllegalStateException.class, secret::reveal);
        assertThrows(IllegalStateException.class, secret::revealBytes);
        assertEquals("SecretValue[redacted]", secret.toString());
        secret.destroy(); // a second call does nothing
        assertTrue(secret.isDestroyed());
    }

    @Test
    void aDestroyedSecretEqualsOnlyItselfAndDoesNotEqualAZeroedOne() {
        SecretValue destroyed = SecretValue.ofBytes(new byte[] {1, 2, 3});
        SecretValue zeros = SecretValue.ofBytes(new byte[] {0, 0, 0});
        destroyed.destroy();
        assertEquals(1, List.of(zeros, destroyed).indexOf(destroyed), "it is still found by itself, and the zeros before it are not taken for it");
        assertNotEquals(destroyed, zeros, "a destroyed value holds no content, so it is not equal to the zeros it was overwritten with");
        assertNotEquals(zeros, destroyed);
        assertEquals(zeros, SecretValue.ofBytes(new byte[] {0, 0, 0}));
    }

    // TODO-CASE A text with an unpaired surrogate is refused instead of becoming the same secret as another text.
    @Test
    void aTextThatHasNoUtf8FormIsRefused() {
        for (String text : List.of("a\uD800", "a\uD801", "a\uDC00b", "\uDE00\uD83D")) {
            assertThrows(IllegalArgumentException.class, () -> SecretValue.of(text));
            assertThrows(IllegalArgumentException.class, () -> SecretValue.fromJson(text));
        }
        assertArrayEquals("a?".getBytes(StandardCharsets.UTF_8), SecretValue.of("a?").revealBytes());
        assertArrayEquals("\uD83D\uDE00".getBytes(StandardCharsets.UTF_8), SecretValue.of("\uD83D\uDE00").revealBytes());
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void aSecretIsNeverEmpty() {
        assertThrows(IllegalArgumentException.class, () -> SecretValue.of(""));
        assertThrows(IllegalArgumentException.class, () -> SecretValue.ofBytes(new byte[0]));
        assertThrows(NullPointerException.class, () -> SecretValue.of(nullValue()));
        assertThrows(NullPointerException.class, () -> SecretValue.ofBytes(nullValue()));
    }

    /** What a person typed is a secret like any other, so an empty text is refused; the empty value is only the one asked for by name. */
    @Test
    void theJsonEntryRefusesAnEmptyTextAndOnlyEmptyMakesTheEmptyValue() {
        assertThrows(IllegalArgumentException.class, () -> SecretValue.fromJson(""));
        SecretValue empty = SecretValue.empty();
        assertEquals(0, empty.length());
        assertTrue(empty.isEmpty());
        assertEquals("SecretValue[redacted]", empty.toString());
        SecretValue nonEmpty = SecretValue.fromJson(TEXT);
        assertFalse(nonEmpty.isEmpty());
        assertEquals(TEXT, new String(nonEmpty.reveal()));
        assertThrows(NullPointerException.class, () -> SecretValue.fromJson(nullValue()));
        assertThrows(NullPointerException.class, () -> SecretValue.clear((char[]) nullValue()));
        assertThrows(NullPointerException.class, () -> SecretValue.clear((byte[]) nullValue()));
    }
}
