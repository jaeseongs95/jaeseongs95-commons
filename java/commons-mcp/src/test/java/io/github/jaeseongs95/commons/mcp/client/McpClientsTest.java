// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class McpClientsTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private static McpSchema.ListToolsResult page(String tool, @Nullable String next) {
        return McpSchema.ListToolsResult.builder(List.of(McpSchema.Tool.builder(tool, Map.of("type", "object")).build()))
                .nextCursor(next).build();
    }

    // TODO-CASE the tool names are read page by page until there is no cursor
    @Test
    void readsEveryPageOfTheToolList() {
        try (McpSyncClient client = mock(McpSyncClient.class)) {
            when(client.listTools(null)).thenReturn(page("one", "a"));
            when(client.listTools("a")).thenReturn(page("two", null));

            assertThat(McpClients.listToolNames(client)).containsExactly("one", "two");
        }
    }

    // TODO-CASE a server that repeats a cursor fails the listing instead of never ending it
    @Test
    void failsWhenACursorRepeats() {
        try (McpSyncClient client = mock(McpSyncClient.class)) {
            when(client.listTools(null)).thenReturn(page("one", "a"));
            when(client.listTools("a")).thenReturn(page("two", "a"));

            assertThatThrownBy(() -> McpClients.listToolNames(client)).isInstanceOf(IllegalStateException.class).hasMessageContaining("cursor");
        }
    }

    // TODO-CASE a broken connection is told by the types of the cause chain, anything else is other
    @Test
    void sortsFailuresByTheTypesOfTheirCauses() {
        assertThat(McpClients.classify(new RuntimeException(new IOException("refused")))).isEqualTo(McpClients.Failure.UNREACHABLE);
        assertThat(McpClients.classify(new RuntimeException(new UnresolvedAddressException()))).isEqualTo(McpClients.Failure.UNREACHABLE);
        assertThat(McpClients.classify(new IllegalStateException("401"))).isEqualTo(McpClients.Failure.OTHER);
    }

    // TODO-CASE a client opened with the token of the server lists its tools, and a wrong token is an authorization failure
    @Test
    void opensAClientAndTellsAWrongTokenApart(@TempDir Path base) throws Exception {
        try (McpTestServer server = McpTestServer.start(base, List.of("alpha", "beta"))) {
            try (McpSyncClient client = McpClients.open(URI.create(server.url()), McpTestServer.BEARER, TIMEOUT, _ -> { })) {
                assertThat(McpClients.listToolNames(client)).containsExactlyInAnyOrder("alpha", "beta");
            }

            Throwable refused = catchThrowable(() -> McpClients.open(URI.create(server.url()), "wrong-token", TIMEOUT, _ -> { }).close());

            assertThat(McpClients.classify(refused)).isEqualTo(McpClients.Failure.AUTH);
        }
    }
}
