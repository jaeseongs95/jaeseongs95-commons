// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.webauthn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class RelyingPartyTest {
    private static final RelyingParty.SettingNames NAMES = new RelyingParty.SettingNames("app.passkey.rp-id", "app.allowed-hosts", "app.passkey.origins");

    private static RelyingParty of(@Nullable String id, List<String> hosts, List<String> origins, int port) {
        return RelyingParty.of(id, hosts, origins, port, NAMES);
    }

    // TODO-CASE Without settings the relying party is localhost on the port, or the one public host over https.
    @Test
    void theDefaultsComeFromTheAllowedHosts() {
        RelyingParty loopback = of(null, List.of("127.0.0.1", "localhost", "::1", "[::1]"), List.of(), 8865);
        assertThat(loopback.id()).isEqualTo("localhost");
        assertThat(loopback.origins()).containsExactly("http://localhost:8865");

        RelyingParty single = of(" ", List.of("127.0.0.1", "ADMIN.EXAMPLE.COM"), List.of(), 9443);
        assertThat(single.id()).isEqualTo("admin.example.com");
        assertThat(single.origins()).containsExactly("https://admin.example.com");
    }

    // TODO-CASE A configured id is lower-cased and the origins may name it or a host below it.
    @Test
    void originsMayBeBelowTheId() {
        RelyingParty party = of("EXAMPLE.COM", List.of("a.example.com", "b.example.com"), List.of(" https://a.example.com ", "https://example.com"), 9443);

        assertThat(party.id()).isEqualTo("example.com");
        assertThat(party.origins()).containsExactlyInAnyOrder("https://a.example.com", "https://example.com");
    }

    // TODO-CASE Several public hosts without an id, or an address as id, are refused with the setting name.
    @Test
    void theIdMustBeOneHostName() {
        assertThatThrownBy(() -> of(null, List.of("a.example.com", "b.example.com"), List.of(), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("app.passkey.rp-id must be set: app.allowed-hosts names several public hosts and a passkey belongs to one");
        assertThatThrownBy(() -> of("127.0.0.1", List.of(), List.of(), 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("app.passkey.rp-id must be a host name, never an address");
        assertThatThrownBy(() -> of("example.com:443", List.of(), List.of(), 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("never an address");
    }

    // TODO-CASE An origin that is malformed, plain HTTP, more than an origin or of another host is refused with the setting name.
    @Test
    void aWrongOriginIsRefused() {
        refused("https://bad host", "is not an origin");
        refused("http://example.com", "must use https");
        refused("https://example.com/path", "scheme, host and port only");
        refused("https://example.com?q=1", "scheme, host and port only");
        refused("https://user@example.com", "scheme, host and port only");
        refused("https://example.com#frag", "scheme, host and port only");
        refused("https://example.com#", "scheme, host and port only");
        refused("https://evil.org", "is not app.passkey.rp-id or a name below it");
        refused("https://notexample.com", "is not app.passkey.rp-id or a name below it");
    }

    private static void refused(String origin, String reason) {
        assertThatThrownBy(() -> of("example.com", List.of("example.com"), List.of(origin), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("app.passkey.origins")
                .hasMessageContaining(reason);
    }
}
