// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.Wrapper;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * A real MCP server for the client tests: the MCP Java SDK server over Streamable HTTP at {@code /mcp}, on an embedded Tomcat on a free port of the loopback
 * address. A filter answers 401 to every request without the bearer token.
 */
final class McpTestServer implements AutoCloseable {

    /** The token that the server admits. */
    static final String BEARER = "right-token";

    private final Tomcat tomcat;
    private final McpSyncServer server;

    private McpTestServer(Tomcat tomcat, McpSyncServer server) {
        this.tomcat = tomcat;
        this.server = server;
    }

    static McpTestServer start(Path base, List<String> toolNames) throws LifecycleException {
        HttpServletStreamableServerTransportProvider transport = HttpServletStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(JsonMapper.builder().build())).mcpEndpoint("/mcp").build();
        McpServer.StreamableSyncSpecification specification = McpServer.sync(transport);
        specification.serverInfo("commons-test", "1.0.0").immediateExecution(true).validateToolInputs(false);
        for (String name : toolNames) {
            Tool tool = Tool.builder(name, Map.of("type", "object")).description("test tool " + name).build();
            specification.toolCall(tool, (_, _) -> CallToolResult.builder().addTextContent("ok").build());
        }
        McpSyncServer server = specification.build();

        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(base.toString());
        Connector connector = new Connector();
        connector.setPort(0);
        connector.setProperty("address", "127.0.0.1");
        tomcat.setConnector(connector);
        Context context = tomcat.addContext("", null);
        Wrapper servlet = Tomcat.addServlet(context, "mcp", transport);
        servlet.setAsyncSupported(true);
        servlet.addMapping("/mcp");
        FilterDef definition = new FilterDef();
        definition.setFilterName("bearer");
        definition.setFilter(bearerFilter());
        definition.setAsyncSupported("true");
        context.addFilterDef(definition);
        FilterMap mapping = new FilterMap();
        mapping.setFilterName("bearer");
        mapping.addURLPattern("/*");
        context.addFilterMap(mapping);
        tomcat.start();
        return new McpTestServer(tomcat, server);
    }

    private static Filter bearerFilter() {
        byte[] expected = ("Bearer " + BEARER).getBytes(StandardCharsets.UTF_8);
        return (request, response, chain) -> {
            String header = ((HttpServletRequest) request).getHeader("Authorization");
            if (header != null && MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8))) {
                chain.doFilter(request, response);
            } else {
                HttpServletResponse denied = (HttpServletResponse) response;
                denied.setHeader("WWW-Authenticate", "Bearer");
                denied.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            }
        };
    }

    String url() {
        return "http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/mcp";
    }

    @Override
    public void close() throws LifecycleException {
        server.close();
        tomcat.stop();
        tomcat.destroy();
    }
}
