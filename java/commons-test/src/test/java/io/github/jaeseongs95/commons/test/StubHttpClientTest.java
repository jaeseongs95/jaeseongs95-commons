// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The client without a network answers what the test says and fails as the test says. */
@VeridgerKind("UNIT")
class StubHttpClientTest {
    private static final HttpRequest REQUEST = HttpRequest.newBuilder(URI.create("https://example.invalid/a")).build();

    // TODO-CASE The stub answers with the status and body of the responder, and passes its IOException on.
    @Test
    void theAnswerAndTheFailureAreTheRespondersOwn() throws IOException {
        try (StubHttpClient client = new StubHttpClient(uri -> new StubHttpClient.Reply(404, java.util.Map.of(), uri.getPath().getBytes(StandardCharsets.UTF_8)))) {
            HttpResponse<String> answer = client.send(REQUEST, HttpResponse.BodyHandlers.ofString());
            assertEquals(404, answer.statusCode());
            assertEquals("/a", answer.body());
            assertThrows(UnsupportedOperationException.class, () -> client.sendAsync(REQUEST, HttpResponse.BodyHandlers.ofString()));
        }
        IOException broken = new IOException("broken");
        try (StubHttpClient client = new StubHttpClient(_ -> {
            throw broken;
        })) {
            assertSame(broken, assertThrows(IOException.class, () -> client.send(REQUEST, HttpResponse.BodyHandlers.ofString())));
        }
    }
}
