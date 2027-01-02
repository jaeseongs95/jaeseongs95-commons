// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;

import javax.net.ssl.SSLHandshakeException;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class SendFailuresTest {

    // TODO-CASE A refused connection or a failed handshake, also deep in the causes, means nothing was sent.
    @Test
    void aFailureBeforeTheRequestWasNotSent() {
        assertThat(SendFailures.notSent(new ConnectException())).isTrue();
        assertThat(SendFailures.notSent(new IOException(new IOException(new ConnectException())))).isTrue();
        assertThat(SendFailures.notSent(new IOException(new SSLHandshakeException("refused")))).isTrue();
    }

    // TODO-CASE Any other failure may have reached the server, also one whose causes go round.
    @Test
    void anyOtherFailureMayHaveBeenSent() {
        assertThat(SendFailures.notSent(new EOFException())).isFalse();
        assertThat(SendFailures.notSent(null)).isFalse();
        IOException second = new IOException("second");
        IOException first = new IOException("first", second);
        second.initCause(first);
        assertThat(SendFailures.notSent(first)).isFalse();
    }
}
