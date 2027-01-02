// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ClientKindTest {
    // TODO-CASE A User-Agent is classified into one fixed browser and system text, also a long one that names the browser at its end.
    @Test
    void classifiesBrowsersAndOperatingSystemsConsistently() {
        assertThat(ClientKind.of(null)).isEqualTo("Other / Other");
        assertThat(ClientKind.of("   ")).isEqualTo("Other / Other");
        assertThat(ClientKind.of("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0.0.0 Safari/537.36")).isEqualTo("Chrome / Windows");
        assertThat(ClientKind.of("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/132.0.0.0 Safari/537.36 Edg/132.0.0.0")).isEqualTo("Edge / Windows");
        assertThat(ClientKind.of("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/537.36 Chrome/131.0.0.0 OPR/114.0.0.0")).isEqualTo("Opera / macOS");
        assertThat(ClientKind.of("Mozilla/5.0 (X11; Linux x86_64; rv:132.0) Gecko/20100101 Firefox/132.0")).isEqualTo("Firefox / Linux");
        assertThat(ClientKind.of("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 FxiOS/132.0 Safari/605.1.15")).isEqualTo("Firefox / iOS");
        assertThat(ClientKind.of("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 CriOS/131.0.0.0 Mobile Safari/537.36")).isEqualTo("Chrome / Android");
        assertThat(ClientKind.of("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 Version/18.0 Safari/605.1.15")).isEqualTo("Safari / macOS");
        assertThat(ClientKind.of("Java-http-client/25.0.2")).isEqualTo("Java-HttpClient / Other");
        assertThat(ClientKind.of("curl/8.10.1")).isEqualTo("Curl / Other");
        assertThat(ClientKind.of("Opera/9.80 (Macintosh; Intel Mac OS X) Presto/2.12")).isEqualTo("Opera / macOS");
        assertThat(ClientKind.of("Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X) Safari/605.1")).isEqualTo("Safari / iOS");
        assertThat(ClientKind.of("Mozilla/5.0 (iPod touch; CPU iPhone OS 15_0) Chrome/100")).isEqualTo("Chrome / iOS");
        assertThat(ClientKind.of("CustomClient/" + "x".repeat(700))).isEqualTo("Other / Other");
        // the whole header is read: Edge names itself at its end
        assertThat(ClientKind.of("Mozilla/5.0 (Windows NT 10.0) " + "x".repeat(700) + " Chrome/131.0 Safari/537.36 Edg/131.0")).isEqualTo("Edge / Windows");
    }
}
