// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.Serial;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.json.JsonMapper;

/** A ticket opens only in the one text its instance wrote, and only before its end. */
@VeridgerKind("SEC")
class SealedTicketsTest {
    private static final Instant NOW = Instant.ofEpochSecond(1_700_000_000L);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** The JSON of these claims is no multiple of three bytes, so its base64url text has other texts of the same bytes. */
    private static final Claims CLAIMS = new Claims(NOW.getEpochSecond() + 60);

    private record Claims(long expires) {
    }

    /** Fills every array with ones, so a test knows the key. */
    private static final class Ones extends SecureRandom {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public void nextBytes(byte[] bytes) {
            Arrays.fill(bytes, (byte) 1);
        }
    }

    private static SealedTickets tickets(SecureRandom random, int maxLength) {
        return new SealedTickets(CLOCK, JSON, random, maxLength);
    }

    private static Optional<Claims> open(SealedTickets tickets, String ticket) {
        return tickets.open(ticket, Claims.class, Claims::expires);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0028")
    void theTextOfATicketIsFixed() {
        SealedTickets tickets = new SealedTickets(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), JSON, new Ones(), 2048);

        String ticket = tickets.seal(new Claims(1));

        assertThat(ticket).isEqualTo("eyJleHBpcmVzIjoxfQ.c17WDNgIaFUk01u86rTkipZmoa8T5hNNO66n4lvO7yE");
        assertThat(open(tickets, ticket)).contains(new Claims(1));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0029")
    void anotherInstanceDoesNotOpenIt() {
        SecureRandom shared = new SecureRandom();
        SealedTickets issuer = tickets(shared, 2048);
        String ticket = issuer.seal(CLAIMS);

        assertThat(open(issuer, ticket)).contains(CLAIMS);
        assertThat(open(tickets(new SecureRandom(), 2048), ticket)).isEmpty();
        assertThat(open(tickets(shared, 2048), ticket)).as("another instance of the same random source").isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0030")
    void malformedAndTamperedTickets() {
        SealedTickets tickets = tickets(new SecureRandom(), 2048);
        String valid = tickets.seal(CLAIMS);
        int dot = valid.indexOf('.');
        String payload = valid.substring(0, dot);
        String signature = valid.substring(dot + 1);
        String tampered = ("A".equals(signature.substring(0, 1)) ? "B" : "A") + signature.substring(1);

        for (String ticket : new String[] {"a".repeat(2049), "no-dot-separator", "." + signature, "!!!invalid-base64!!!." + signature, payload + ".!!!invalid-base64!!!",
            payload + "." + tampered}) {
            assertThat(open(tickets, ticket)).as(ticket).isEmpty();
        }
        assertThat(tickets.open(null, Claims.class, Claims::expires)).isEmpty();
        assertThat(open(tickets, tickets.seal("not-a-claims-object"))).as("signed, and of another shape").isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0031")
    void onlyTheCanonicalTextOpens() {
        SealedTickets tickets = tickets(new SecureRandom(), 2048);
        String valid = tickets.seal(CLAIMS);
        int dot = valid.indexOf('.');
        String payload = valid.substring(0, dot);
        String signature = valid.substring(dot + 1);
        assertThat(open(tickets, valid)).contains(CLAIMS);

        // A HMAC-SHA256 is 32 bytes: 43 characters whose last one carries two spare bits.
        assertThat(signature).hasSize(43);
        assertThat(variants(payload)).isNotEmpty();
        for (String variant : variants(signature)) {
            assertThat(Base64.getUrlDecoder().decode(variant)).isEqualTo(Base64.getUrlDecoder().decode(signature));
            assertThat(open(tickets, payload + "." + variant)).as("signature %s", variant).isEmpty();
        }
        for (String variant : variants(payload)) {
            assertThat(open(tickets, variant + "." + signature)).as("payload %s", variant).isEmpty();
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0032")
    void whatCannotBeSealedIsRefused() {
        SecureRandom random = new SecureRandom();

        assertThatThrownBy(() -> tickets(random, 64).seal("x".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tickets(random, 2048).seal(nullValue())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> tickets(random, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SealedTickets(nullValue(), JSON, random, 64)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SealedTickets(CLOCK, nullValue(), random, 64)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> tickets(nullValue(), 64)).isInstanceOf(NullPointerException.class);
    }

    // TODO-CASE A ticket opens up to the second before its end, and from that second on it does not.
    @Test
    void aTicketEndsAtItsExpiry() {
        SealedTickets tickets = tickets(new SecureRandom(), 2048);
        Claims lastSecond = new Claims(NOW.getEpochSecond() + 1);

        assertThat(open(tickets, tickets.seal(lastSecond))).contains(lastSecond);
        assertThat(open(tickets, tickets.seal(new Claims(NOW.getEpochSecond())))).isEmpty();
        assertThat(open(tickets, tickets.seal(new Claims(NOW.getEpochSecond() - 10)))).isEmpty();
    }

    // TODO-CASE A ticket longer than the limit of an instance is not opened, also when its signature is right.
    @Test
    void theLengthLimitHoldsWhenOpening() {
        SealedTickets longer = tickets(new Ones(), 2048);
        String ticket = longer.seal(CLAIMS);
        assertThat(open(longer, ticket)).contains(CLAIMS);

        assertThat(open(tickets(new Ones(), ticket.length()), ticket)).contains(CLAIMS);
        assertThat(open(tickets(new Ones(), ticket.length() - 1), ticket)).isEmpty();
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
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
