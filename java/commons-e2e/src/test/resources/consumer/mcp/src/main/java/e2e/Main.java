// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.jaeseongs95.commons.mcp.client.Resolution;
import io.github.jaeseongs95.commons.mcp.client.ToolNamespace;
import io.github.jaeseongs95.commons.mcp.schema.SchemaDocument;

/** Uses the client and schema parts. No Spring Web MVC and no servlet API are here. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Resolution found = ToolNamespace.resolve(List.of("app_get", "app_save"), List.of("get", "save"));
        System.out.println("e2e.namespace=" + (found instanceof Resolution.Found namespace ? namespace.tool("get") : found.toString()));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of());
        SchemaDocument document = SchemaDocument.copyOf(schema);
        document.closeObjects();
        System.out.println("e2e.schema.open=" + document.toSdk().get("additionalProperties"));
        System.out.println("e2e.webmvc=" + present("org.springframework.web.servlet.DispatcherServlet"));
        System.out.println("e2e.servlet=" + present("jakarta.servlet.Servlet"));
    }

    private static boolean present(String type) {
        try {
            Class.forName(type, false, Main.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }
}
