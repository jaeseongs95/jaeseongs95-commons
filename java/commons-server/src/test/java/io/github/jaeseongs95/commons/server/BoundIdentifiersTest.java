// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** An ID verifies only with the key and the values it was bound to. */
@VeridgerKind("SEC")
class BoundIdentifiersTest {
    private static final String ISSUED = "session-1.XppZZwztcZ29YYS7GsAbpQ";

    private static byte[] key() {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) i;
        }
        return key;
    }

    private static BoundIdentifiers identifiers() {
        return new BoundIdentifiers(key(), 16, 128);
    }

    // TODO-CASE the text of a bound ID is the ID, a dot and the first bytes of HMAC-SHA256 over the ID and the values separated by NUL
    @Test
    void theTextIsFixed() {
        assertThat(identifiers().issue("session-1", "principal-a", "family-a")).isEqualTo(ISSUED);
        assertThat(identifiers().issue("session-1")).isEqualTo("session-1.-uHw4zuFxvOMfT39LyhZyQ");
        assertThat(identifiers().verifies(ISSUED, "principal-a", "family-a")).isTrue();
    }

    // TODO-CASE other values, another order, another key or a changed text do not verify
    @Test
    void anythingElseDoesNotVerify() {
        byte[] other = key();
        other[0] = 1;
        assertThat(identifiers().verifies(ISSUED, "principal-b", "family-a")).isFalse();
        assertThat(identifiers().verifies(ISSUED, "family-a", "principal-a")).isFalse();
        assertThat(identifiers().verifies(ISSUED, "principal-a")).isFalse();
        assertThat(identifiers().verifies(ISSUED.replace("session-1", "session-2"), "principal-a", "family-a")).isFalse();
        assertThat(identifiers().verifies(ISSUED + "A", "principal-a", "family-a")).isFalse();
        assertThat(identifiers().verifies(ISSUED.substring(0, ISSUED.length() - 1), "principal-a", "family-a")).isFalse();
        assertThat(new BoundIdentifiers(other, 16, 128).verifies(ISSUED, "principal-a", "family-a")).isFalse();
        for (String text : Arrays.asList(null, "", "session-1", ".XppZZwztcZ29YYS7GsAbpQ", "session-1.", "session 1.XppZZwztcZ29YYS7GsAbpQ")) {
            assertThat(identifiers().verifies(text, "principal-a", "family-a")).as("%s", text).isFalse();
        }
    }

    // TODO-CASE a bound value with a NUL, which would move the border between two values, is refused
    @Test
    void aNulInABoundValueIsRefused() {
        String text = identifiers().issue("id", "a", "b");

        assertThatThrownBy(() -> identifiers().issue("id", "a\0b")).isInstanceOf(IllegalArgumentException.class);
        assertThat(identifiers().verifies(text, "a\0b")).isFalse();
    }

    // TODO-CASE an ID that is not printable ASCII and a text longer than the limit are neither issued nor accepted
    @Test
    void theTextIsPrintableAndBounded() {
        for (String id : new String[] {"", "a b", "a\nb", "\u00e9"}) {
            assertThatThrownBy(() -> identifiers().issue(id, "p")).as("%s", id).isInstanceOf(IllegalArgumentException.class);
        }
        BoundIdentifiers exact = new BoundIdentifiers(key(), 16, ISSUED.length());
        assertThat(exact.issue("session-1", "principal-a", "family-a")).isEqualTo(ISSUED);
        BoundIdentifiers shorter = new BoundIdentifiers(key(), 16, ISSUED.length() - 1);
        assertThatThrownBy(() -> shorter.issue("session-1", "principal-a", "family-a")).isInstanceOf(IllegalArgumentException.class);
        assertThat(shorter.verifies(ISSUED, "principal-a", "family-a")).isFalse();
    }

    // TODO-CASE an empty key, a tag of no or too many bytes and a limit below one are refused
    @Test
    void unusableSettingsAreRefused() {
        assertThatThrownBy(() -> new BoundIdentifiers(new byte[0], 16, 128)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundIdentifiers(key(), 0, 128)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundIdentifiers(key(), 33, 128)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundIdentifiers(key(), 16, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
