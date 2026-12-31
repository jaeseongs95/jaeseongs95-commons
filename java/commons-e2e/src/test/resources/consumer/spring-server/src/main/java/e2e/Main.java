// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

public final class Main {
    public static void main(String[] args) throws IOException, InterruptedException {
        try (ConfigurableApplicationContext application = SpringApplication.run(Application.class, "--server.port=0", "--server.address=127.0.0.1");
                HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            URI base = URI.create("http://127.0.0.1:" + application.getEnvironment().getRequiredProperty("local.server.port"));
            print(client, "greeting", HttpRequest.newBuilder(base.resolve("/greeting")).header("Accept-Language", "fr"));
            print(client, "txCheck", HttpRequest.newBuilder(base.resolve("/tx-check")));
            print(client, "guardedCheck", HttpRequest.newBuilder(base.resolve("/guarded-check")));
            print(client, "small", json(base, HttpRequest.BodyPublishers.ofString("{\"a\":1}")));
            byte[] large = ("{\"a\":\"" + "x".repeat(64) + "\"}").getBytes(StandardCharsets.UTF_8);
            print(client, "large", json(base, HttpRequest.BodyPublishers.ofByteArray(large)));
            // No declared length: the body is sent chunked.
            print(client, "chunked", json(base, HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(large))));
        }
    }

    private static HttpRequest.Builder json(URI base, HttpRequest.BodyPublisher body) {
        return HttpRequest.newBuilder(base.resolve("/echo")).header("Content-Type", "application/json").POST(body);
    }

    private static void print(HttpClient client, String name, HttpRequest.Builder request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        System.out.println("e2e." + name + ".status=" + response.statusCode());
        System.out.println("e2e." + name + ".body=" + response.body());
        // Read by the literal names: the server writes them by the constants of commons-server.
        System.out.println("e2e." + name + ".csp=" + response.headers().firstValue("Content-Security-Policy").orElse("absent"));
        System.out.println("e2e." + name + ".referrer=" + response.headers().firstValue("Referrer-Policy").orElse("absent"));
        System.out.println("e2e." + name + ".refusal=" + response.headers().firstValue("X-Refusal").orElse("none"));
    }
}
