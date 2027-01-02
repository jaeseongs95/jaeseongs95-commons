// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import static io.github.jaeseongs95.commons.mcp.tool.Nulls.nullValue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ToolRegistryTest {

    /** A server that keeps the tools it is given, by name. */
    private final List<Tool> served = new ArrayList<>();
    private final AtomicBoolean addFails = new AtomicBoolean();
    private final McpSyncServer server = server();

    private McpSyncServer server() {
        McpSyncServer mock = mock(McpSyncServer.class);
        when(mock.listTools()).thenAnswer(_ -> List.copyOf(served));
        doAnswer(call -> {
            if (addFails.get()) {
                throw new IllegalStateException("the server refuses");
            }
            SyncToolSpecification specification = call.getArgument(0);
            served.removeIf(tool -> tool.name().equals(specification.tool().name()));
            served.add(specification.tool());
            return null;
        }).when(mock).addTool(any());
        return mock;
    }

    private static Tool tool(String name, String description, String property) {
        return Tool.builder(name, Map.of("type", "object", "properties", Map.of(property, Map.of("type", "string"))))
                .description(description).build();
    }

    private static ToolAdapter adapter(String name) {
        return () -> name;
    }

    private static void declare(ToolRegistry registry, String name, List<Tool> tools) {
        registry.declare(adapter(name), tools, (_, _) -> CallToolResult.builder().addTextContent("ok").build());
    }

    // TODO-CASE a tool whose name is null is refused with the adapter that gave it
    @Test
    void refusesNullToolName() {
        ToolRegistry registry = new ToolRegistry(server);

        assertThatThrownBy(() -> declare(registry, nullValue(), List.of())).isInstanceOf(NullPointerException.class).hasMessageContaining("toolName of");
    }

    // TODO-CASE an adapter that declares no tool or two tools is refused
    @Test
    void refusesAdapterWithOtherThanOneTool() {
        ToolRegistry registry = new ToolRegistry(server);

        assertThatThrownBy(() -> declare(registry, "empty_tool", List.of())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exactly one @McpTool method").hasMessageContaining("found 0");
        assertThatThrownBy(() -> declare(registry, "first_tool", List.of(tool("first_tool", "a", "x"), tool("second_tool", "b", "x"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("found 2");
    }

    // TODO-CASE an adapter whose toolName differs from its declared tool is refused
    @Test
    void refusesMismatchedToolName() {
        ToolRegistry registry = new ToolRegistry(server);

        assertThatThrownBy(() -> declare(registry, "declared_name", List.of(tool("different_name", "a", "x"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("declared_name").hasMessageContaining("different_name");
    }

    // TODO-CASE two adapters of one tool name are refused
    @Test
    void refusesDuplicateToolName() {
        ToolRegistry registry = new ToolRegistry(server);
        declare(registry, "dup_tool", List.of(tool("dup_tool", "a", "x")));

        assertThatThrownBy(() -> declare(registry, "dup_tool", List.of(tool("dup_tool", "b", "x"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("duplicate MCP tool adapter").hasMessageContaining("dup_tool");
    }

    // TODO-CASE a registration that failed is repeated by the next one, with the schema of then
    @Test
    void registersAgainWhatAFailedRegistrationLeftOut() {
        ToolRegistry registry = new ToolRegistry(server);
        declare(registry, "one", List.of(tool("one", "a", "first")));
        addFails.set(true);
        assertThatThrownBy(() -> registry.publish(UnaryOperator.identity())).isInstanceOf(IllegalStateException.class);
        addFails.set(false);

        registry.publish(_ -> tool("one", "a", "second"));

        assertThat(served).singleElement().satisfies(tool ->
                assertThat(tool.inputSchema().get("properties").toString()).contains("second").doesNotContain("first"));
    }

    // TODO-CASE a changed schema is switched in place and announced once, and an unchanged one is left alone
    @Test
    void switchesAChangedSchemaInPlace() {
        ToolRegistry registry = new ToolRegistry(server);
        declare(registry, "one", List.of(tool("one", "a", "first")));
        registry.publish(UnaryOperator.identity());
        Tool registered = served.getFirst();

        registry.publish(_ -> tool("one", "a", "second"));
        registry.publish(_ -> tool("one", "a", "second"));

        assertThat(served.getFirst()).isSameAs(registered);
        assertThat(registered.inputSchema().get("properties").toString()).contains("second");
        verify(server, times(1)).addTool(any());
        verify(server, times(1)).notifyToolsListChanged();
    }

    // TODO-CASE a changed description replaces the tool
    @Test
    void replacesAToolWhoseDescriptionChanged() {
        ToolRegistry registry = new ToolRegistry(server);
        declare(registry, "one", List.of(tool("one", "a", "x")));
        registry.publish(UnaryOperator.identity());

        registry.publish(_ -> tool("one", "b", "x"));

        assertThat(served).singleElement().extracting(Tool::description).isEqualTo("b");
        verify(server, times(2)).addTool(any());
    }

    // TODO-CASE a changed title replaces the tool once, and the same definition changes nothing at the next publishing
    @Test
    void replacesAToolWhoseTitleChangedOnce() {
        ToolRegistry registry = new ToolRegistry(server);
        declare(registry, "one", List.of(tool("one", "a", "x")));
        registry.publish(UnaryOperator.identity());
        UnaryOperator<Tool> titled = tool -> Tool.builder(tool.name(), tool.inputSchema()).title("One").description(tool.description())
                .build();

        registry.publish(titled);
        registry.publish(titled);

        assertThat(served).singleElement().extracting(Tool::title).isEqualTo("One");
        verify(server, times(2)).addTool(any());
        verify(server, never()).notifyToolsListChanged();
    }
}
