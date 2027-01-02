// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

import io.github.jaeseongs95.commons.mcp.schema.LiveSchema;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.springframework.aop.support.AopUtils;

/**
 * The tools of a server: one tool for each {@link ToolAdapter}, registered on the server in the order of their names and kept up to date when their definitions
 * change. The definition of a tool is its declared one with the overlay of the application applied at each {@link #publish}. A tool whose input schema alone changed
 * is switched in place ({@link LiveSchema}), so a client that lists the tools meanwhile gets the old or the new definition and never a partial list; a tool that is
 * new to the server, or of which anything else changed, is added, which the server announces itself.
 */
public final class ToolRegistry {

    private record Declared(Tool tool, BiFunction<McpSyncServerExchange, CallToolRequest, CallToolResult> handler) {
    }

    private final McpSyncServer server;
    private final Map<String, Declared> declared = new TreeMap<>();
    private final Map<String, LiveSchema> liveSchemas = new HashMap<>();

    /**
     * An empty registry.
     *
     * @param server the server that the tools are registered on
     */
    public ToolRegistry(McpSyncServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    /**
     * Takes the tool of an adapter, which is registered at the next {@link #publish}.
     *
     * @param adapter the adapter
     * @param tools the definitions that the declarations of the adapter give: exactly one, named like the adapter
     * @param handler answers a call of the tool
     * @throws IllegalStateException when the adapter declares other than one tool, its name differs, or another adapter has it
     */
    public synchronized void declare(ToolAdapter adapter, List<Tool> tools,
            BiFunction<McpSyncServerExchange, CallToolRequest, CallToolResult> handler) {
        String type = AopUtils.getTargetClass(adapter).getName();
        String expected = Objects.requireNonNull(adapter.toolName(), "toolName of " + type);
        if (tools.size() != 1) {
            throw new IllegalStateException("tool adapter " + type + " must declare exactly one @McpTool method, found " + tools.size());
        }
        Tool tool = tools.getFirst();
        if (!Objects.equals(expected, tool.name())) {
            throw new IllegalStateException("tool adapter " + type + " declares toolName()=" + expected + " but @McpTool name=" + tool.name());
        }
        if (declared.containsKey(expected)) {
            throw new IllegalStateException("duplicate MCP tool adapter for " + expected);
        }
        declared.put(expected, new Declared(tool, Objects.requireNonNull(handler, "handler")));
    }

    /**
     * Registers the declared tools, or brings the registered ones up to date. A failure of the server leaves the tools that were registered; the next call registers
     * the rest.
     *
     * @param overlay gives the definition of a tool from its declared one
     */
    public synchronized void publish(UnaryOperator<Tool> overlay) {
        Map<String, Tool> registered = new LinkedHashMap<>();
        server.listTools().forEach(tool -> registered.put(tool.name(), tool));
        List<SyncToolSpecification> added = new ArrayList<>();
        boolean switched = false;
        for (Map.Entry<String, Declared> entry : declared.entrySet()) {
            String name = entry.getKey();
            Tool wanted = overlay.apply(entry.getValue().tool());
            LiveSchema live = liveSchemas.get(name);
            if (live == null) {
                live = new LiveSchema(wanted.inputSchema());
                liveSchemas.put(name, live);
                added.add(specification(wanted, live, entry.getValue()));
            } else if (!registered.containsKey(name)) {
                // an earlier registration failed: the schema that was kept may be stale
                live.switchTo(wanted.inputSchema());
                added.add(specification(wanted, live, entry.getValue()));
            } else if (!Objects.equals(wanted, registered.get(name))) {
                if (!sameBesideItsInput(wanted, registered.get(name))) {
                    // the SDK keeps the rest in the definition it holds, which cannot be switched in place: the tool is replaced, and announced by the SDK
                    added.add(specification(wanted, live, entry.getValue()));
                }
                live.switchTo(wanted.inputSchema());
                switched = true;
            }
        }
        boolean announced = false;
        try {
            added.forEach(server::addTool);
            announced = !added.isEmpty();
        } finally {
            // a schema switched in place is not seen by the server, so it is announced here, once
            if (switched && !announced) {
                server.notifyToolsListChanged();
            }
        }
    }

    private static boolean sameBesideItsInput(Tool one, Tool other) {
        return Objects.equals(one.description(), other.description()) && Objects.equals(one.title(), other.title())
                && Objects.equals(one.annotations(), other.annotations()) && Objects.equals(one.outputSchema(), other.outputSchema())
                && Objects.equals(one.meta(), other.meta()) && Objects.equals(one.icons(), other.icons());
    }

    private static SyncToolSpecification specification(Tool definition, LiveSchema schema, Declared tool) {
        Tool.Builder registered = Tool.builder(definition.name(), schema).title(definition.title()).description(definition.description())
                .annotations(definition.annotations()).meta(definition.meta()).icons(definition.icons());
        if (definition.outputSchema() != null) {
            registered.outputSchema(definition.outputSchema());
        }
        return SyncToolSpecification.builder().tool(registered.build()).callHandler(tool.handler()).build();
    }
}
