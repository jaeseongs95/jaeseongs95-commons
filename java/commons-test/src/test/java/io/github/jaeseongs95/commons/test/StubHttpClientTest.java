// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The client without a network answers what the test says and fails as the test says. */
@VeridgerKind("UNIT")
class StubHttpClientTest {
    private static final HttpRequest REQUEST = HttpRequest.newBuilder(URI.create("https://example.invalid/a")).build();

    @Test
    @VeridgerCase("CF-TC-UNIT-0256")
    void theAnswerAndTheFailureAreTheRespondersOwn() throws IOException {
        try (StubHttpClient client = new StubHttpClient(uri -> new StubHttpClient.Reply(404, java.util.Map.of(), uri.getPath().getBytes(StandardCharsets.UTF_8)))) {
            HttpResponse<String> answer = client.send(REQUEST, HttpResponse.BodyHandlers.ofString());
            assertEquals(404, answer.statusCode());
            assertEquals("/a", answer.body());
            CompletableFuture<HttpResponse<String>> later = client.sendAsync(REQUEST, HttpResponse.BodyHandlers.ofString());
            assertTrue(later.isDone());
            assertEquals("/a", later.join().body());
        }
        IOException broken = new IOException("broken");
        try (StubHttpClient client = new StubHttpClient(_ -> {
            throw broken;
        })) {
            assertSame(broken, assertThrows(IOException.class, () -> client.send(REQUEST, HttpResponse.BodyHandlers.ofString())));
            CompletableFuture<HttpResponse<String>> later = client.sendAsync(REQUEST, HttpResponse.BodyHandlers.ofString());
            assertSame(broken, assertThrows(CompletionException.class, later::join).getCause());
        }
    }
}
