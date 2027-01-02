// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeMap;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * A real Tomcat with the filter before one servlet that writes the parameters it sees. The same form is sent with a length, which Tomcat parses itself, and in chunks, which the filter
 * decodes: both must answer the same.
 */
@VeridgerKind("UNIT")
class BodyGuardFilterTomcatTest {
    private static final String UTF_8_FORM = "application/x-www-form-urlencoded; charset=UTF-8";

    /** The parameters of the request, sorted by name with the values in their order; 400 when Tomcat cannot parse them. */
    private static final class Parameters extends HttpServlet {
        private static final long serialVersionUID = 1L;

        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
            TreeMap<String, String> sorted = new TreeMap<>();
            try {
                request.getParameterMap().forEach((name, values) -> sorted.put(name, Arrays.toString(values)));
            } catch (IllegalStateException invalid) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return;
            }
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(sorted.toString());
        }
    }

    private static Tomcat start(Path base) throws LifecycleException {
        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(base.toString());
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("address", "127.0.0.1");
        Context context = tomcat.addContext("", base.toString());
        FilterDef definition = new FilterDef();
        definition.setFilterName("guard");
        definition.setFilter(BodyGuardFilter.of(new BodyGuardFilter.Settings(1 << 20, BodyGuardFilter.ContentTypes.any(), Set.of(), 1000),
                (_, _, _, _, _) -> {
                }));
        context.addFilterDef(definition);
        FilterMap mapping = new FilterMap();
        mapping.setFilterName("guard");
        mapping.addURLPattern("/*");
        context.addFilterMap(mapping);
        Tomcat.addServlet(context, "parameters", new Parameters());
        context.addServletMappingDecoded("/*", "parameters");
        tomcat.start();
        return tomcat;
    }

    private static String send(HttpClient client, URI target, String method, String type, byte[] body, boolean chunked) throws IOException, InterruptedException {
        HttpRequest.BodyPublisher publisher = chunked ? HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body))
                : HttpRequest.BodyPublishers.ofByteArray(body);
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(target).header("Content-Type", type).method(method, publisher).build(),
                HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? response.body() : "status " + response.statusCode();
    }

    // TODO-CASE A form sent in chunks gives the same parameters, or the same refusal, as Tomcat gives for the same form sent with a length.
    @Test
    void aChunkedFormIsReadAsTomcatReadsTheSameFormWithALength(@TempDir Path base) throws Exception {
        String[] forms = {
            "a=1&b=2", "a=1&&a=2&", "flag", "flag&x=", "a==b", "a=x+y&b+c=%2B%3D%26", "k=%EA%B0%80&%ED%95%9C=1", "a=%00", "a=%2F%5C%25",
            "=x", "=", "ok=1&=", "a=%ZZ", "a=%4", "a=%", "%G1=x", "a=%FF", "a=%C3",
            "a=1&".repeat(1000), "a=1&".repeat(1000) + "b=2", "&&" + "a=1&".repeat(999),
        };
        Tomcat tomcat = start(base);
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            URI target = URI.create("http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + "/form");
            for (String form : forms) {
                byte[] body = form.getBytes(StandardCharsets.US_ASCII);
                String label = form.length() > 60 ? form.substring(0, 60) : form;

                assertThat(send(client, target, "POST", UTF_8_FORM, body, true)).as(label).isEqualTo(send(client, target, "POST", UTF_8_FORM, body, false));
            }
            URI query = target.resolve("/form?q=1&a=0");
            byte[] body = "a=2&q=3".getBytes(StandardCharsets.US_ASCII);
            assertThat(send(client, query, "POST", UTF_8_FORM, body, true)).isEqualTo(send(client, query, "POST", UTF_8_FORM, body, false))
                    .isEqualTo("{a=[0, 2], q=[1, 3]}");
            byte[] latin = "n=caf%E9".getBytes(StandardCharsets.US_ASCII);
            String latinForm = "application/x-www-form-urlencoded; charset=ISO-8859-1";
            assertThat(send(client, target, "POST", latinForm, latin, true)).isEqualTo(send(client, target, "POST", latinForm, latin, false))
                    .isEqualTo("{n=[café]}");
            assertThat(send(client, query, "PUT", UTF_8_FORM, body, true)).isEqualTo(send(client, query, "PUT", UTF_8_FORM, body, false));
        } finally {
            tomcat.stop();
            tomcat.destroy();
        }
    }
}
