// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text of a position in a list. */
@VeridgerKind("UNIT")
class CursorCodecTest {
    // TODO-CASE a cursor has the fixed text of its fields, so a cursor handed out before still leads to its page
    @Test
    void theTextOfACursorIsFixed() {
        assertCursor("SVNTVUVTCjIwMjYtMTEtMjdUMDA6MDA6MDBaCklTUy0wMDE.7861d04d", "ISSUES", "2026-11-27T00:00:00Z", "ISS-001");
        assertCursor("VEFTS1MKClRTSy0wMDE.1081e7e3", "TASKS", "", "TSK-001");
        assertCursor("U0VBUkNICmENYuKArmMKaWTigK4.8f174eee", "SEARCH", "a\rb\u202Ec", "id\u202E");
        assertCursor("SVNTVUVTCvCfmIAKaWQ.6772e618", "ISSUES", "\uD83D\uDE00", "id");
        assertCursor(".e3b0c442", "");
        assertFalse(CursorCodec.encode("ISSUES", "ISS-001").contains("ISS"));
    }

    // TODO-CASE a damaged cursor or one with another number of fields gives nothing
    @Test
    void aDamagedCursorGivesNothing() {
        String cursor = CursorCodec.encode("ISSUES", "key", "id");
        for (String refused : List.of("", "nodot", ".12345678", "!!!invalid-base64!!!.12345678", cursor.substring(0, cursor.length() - 1),
                cursor.substring(0, cursor.length() - 3), cursor + "0", "A" + cursor, cursor.replace(".", "=."),
                "SVNTVUVTCm9ubHlvbmU.e62f60d9")) {
            assertEquals(Optional.empty(), CursorCodec.decode(refused, 3), refused);
        }
        assertEquals(Optional.empty(), CursorCodec.decode(cursor, 2));
        assertEquals(Optional.empty(), CursorCodec.decode(cursor, 4));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.decode(cursor, 0));
    }

    // TODO-CASE bytes that are not UTF-8 are damage, also with the checksum of the text with replacement characters
    @Test
    void aCursorThatIsNotUtf8IsDamaged() {
        byte[] payload = "ISSUES\nkey\nid?".getBytes(StandardCharsets.UTF_8);
        payload[payload.length - 1] = (byte) 0xFF;
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(payload) + "." + Digests.sha256Hex("ISSUES\nkey\nid\uFFFD").substring(0, 8);

        assertEquals(Optional.empty(), CursorCodec.decode(token, 3));
    }

    // TODO-CASE a field that a cursor cannot carry is refused when the cursor is made
    @Test
    void aFieldThatCannotBeCarriedIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.encode("a\nb"));
        assertThrows(IllegalArgumentException.class, () -> CursorCodec.encode("k", "a\uD800"));
        assertThrows(IllegalArgumentException.class, CursorCodec::encode);
    }

    private static void assertCursor(String cursor, String... fields) {
        assertEquals(cursor, CursorCodec.encode(fields));
        assertEquals(Optional.of(List.of(fields)), CursorCodec.decode(cursor, fields.length));
    }
}
