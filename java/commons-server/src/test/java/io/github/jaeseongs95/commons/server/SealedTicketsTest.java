// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A ticket opens only in the one text its instance wrote. */
@VeridgerKind("SEC")
class SealedTicketsTest {
    private static final byte[] PAYLOAD = "{\"expires\":1}".getBytes(StandardCharsets.UTF_8);

    /** Fills every array with ones, so a test knows the key. */
    private static final class Ones extends SecureRandom {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public void nextBytes(byte[] bytes) {
            Arrays.fill(bytes, (byte) 1);
        }
    }

    // TODO-CASE The text of a ticket is base64url(payload).base64url(HMAC-SHA256), unchanged for the same key and payload.
    @Test
    void theTextOfATicketIsFixed() {
        SealedTickets tickets = new SealedTickets(new Ones(), 2048);

        String ticket = tickets.seal(PAYLOAD);

        assertThat(ticket).isEqualTo("eyJleHBpcmVzIjoxfQ.c17WDNgIaFUk01u86rTkipZmoa8T5hNNO66n4lvO7yE");
        assertThat(tickets.open(ticket)).hasValueSatisfying(opened -> assertThat(opened).isEqualTo(PAYLOAD));
    }

    // TODO-CASE Each instance has a key of its own, so a ticket of one never opens in another.
    @Test
    void anotherInstanceDoesNotOpenIt() {
        String ticket = new SealedTickets(new SecureRandom(), 2048).seal(PAYLOAD);

        assertThat(new SealedTickets(new SecureRandom(), 2048).open(ticket)).isEmpty();
    }

    // TODO-CASE A missing, oversized, malformed or tampered ticket opens nothing.
    @Test
    void malformedAndTamperedTickets() {
        SealedTickets tickets = new SealedTickets(new SecureRandom(), 2048);
        String valid = tickets.seal(PAYLOAD);
        int dot = valid.indexOf('.');
        String payload = valid.substring(0, dot);
        String signature = valid.substring(dot + 1);
        String tampered = ("A".equals(signature.substring(0, 1)) ? "B" : "A") + signature.substring(1);

        for (String ticket : new String[] {"a".repeat(2049), "no-dot-separator", "." + signature, "!!!invalid-base64!!!." + signature, payload + ".!!!invalid-base64!!!",
            payload + "." + tampered}) {
            assertThat(tickets.open(ticket)).as(ticket).isEmpty();
        }
        assertThat(tickets.open(null)).isEmpty();
    }

    // TODO-CASE Only the canonical text opens: padding or other spare bits of the last character name the same bytes and are refused.
    @Test
    void onlyTheCanonicalTextOpens() {
        SealedTickets tickets = new SealedTickets(new SecureRandom(), 2048);
        String valid = tickets.seal(PAYLOAD);
        int dot = valid.indexOf('.');
        String payload = valid.substring(0, dot);
        String signature = valid.substring(dot + 1);

        // A HMAC-SHA256 is 32 bytes: 43 characters whose last one carries two spare bits.
        assertThat(signature).hasSize(43);
        for (String variant : variants(signature)) {
            assertThat(Base64.getUrlDecoder().decode(variant)).isEqualTo(Base64.getUrlDecoder().decode(signature));
            assertThat(tickets.open(payload + "." + variant)).as("signature %s", variant).isEmpty();
        }
        for (String variant : variants(payload)) {
            assertThat(tickets.open(variant + "." + signature)).as("payload %s", variant).isEmpty();
        }
    }

    // TODO-CASE An empty or too long payload is not sealed, and no instance is made without a random source or a length.
    @Test
    void whatCannotBeSealedIsRefused() {
        SealedTickets tickets = new SealedTickets(new SecureRandom(), 64);

        assertThatThrownBy(() -> tickets.seal(new byte[0])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tickets.seal(new byte[64])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SealedTickets(new SecureRandom(), 0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> variants(String canonical) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        int rest = canonical.length() % 4;
        if (rest == 0) {
            return List.of();
        }
        char last = canonical.charAt(canonical.length() - 1);
        return List.of(canonical + "=".repeat(4 - rest), canonical.substring(0, canonical.length() - 1) + alphabet.charAt(alphabet.indexOf(last) ^ 1));
    }
}
