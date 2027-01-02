// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.json.JsonFactory;

/**
 * Asks a service on this computer once whether it is up. A probe of {@link #loopback} or {@link #over} asks {@code http://127.0.0.1:<port><path>} and takes an answer for up
 * that has the status 200 and a JSON object whose own {@code status} is {@code UP}. Its {@link ProbeResult#detail()} of any other answer is {@code HTTP <n>} (a redirect is
 * not followed), {@code the answer was not UP}, {@code no answer (…)}, {@code invalid answer (…)} or {@code unreadable response (…)}, with the kind of the failure.
 */
@FunctionalInterface
public interface HealthProbe extends AutoCloseable {

    /**
     * Asks once.
     *
     * @param port the port of the service, 1 to 65535
     * @return the answer
     * @throws InterruptedException when the thread is interrupted while the answer is waited for; its interrupt mark is cleared
     * @throws IllegalArgumentException when the port is out of range
     */
    ProbeResult probe(int port) throws InterruptedException;

    /** Ends what the probe holds; a probe without anything of its own has nothing to end. */
    @Override
    default void close() {
    }

    /**
     * A probe with a client of its own, which follows no redirect and uses no proxy, and which {@link #close} closes.
     *
     * @param path the path that is asked, starting with {@code /}
     * @param timeout the time of one connection and of one whole answer
     * @param maxBodyBytes how much of a body is judged; what follows is not read
     * @return the probe
     * @throws IllegalArgumentException when the path does not start with {@code /}, or the timeout or the size is not positive
     */
    static HealthProbe loopback(String path, Duration timeout, int maxBodyBytes) {
        DownloadingProbe.requireValid(path, timeout, maxBodyBytes);
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.of(null))
                .connectTimeout(timeout)
                .build();
        return new DownloadingProbe(client, true, path, timeout, maxBodyBytes);
    }

    /**
     * A probe on a client of the caller, which stays the caller's to close.
     *
     * @param client a client that follows no redirect
     * @param path as for {@link #loopback}
     * @param timeout the time of one whole answer
     * @param maxBodyBytes as for {@link #loopback}
     * @return the probe
     * @throws IllegalArgumentException as for {@link #loopback}, and when the client follows redirects
     */
    static HealthProbe over(HttpClient client, String path, Duration timeout, int maxBodyBytes) {
        DownloadingProbe.requireValid(path, timeout, maxBodyBytes);
        if (client.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException("httpClient must use Redirect.NEVER");
        }
        return new DownloadingProbe(client, false, path, timeout, maxBodyBytes);
    }

    /**
     * Whether the {@code status} of a health answer itself is {@code UP}; that of a component of it does not count.
     *
     * @param body the body of the answer
     * @return whether it is one JSON object that says so
     */
    static boolean isUpBody(@Nullable String body) {
        if (body == null) {
            return false;
        }
        // a program that asks for the health of a service may run without an application context, so there is no mapper of Spring to use
        try (JsonParser parser = new JsonFactory().createParser(ObjectReadContext.empty(), body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return false;
            }
            boolean up = false;
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                boolean status = "status".equals(parser.currentName());
                JsonToken value = parser.nextToken();
                if (status) {
                    up = value == JsonToken.VALUE_STRING && "UP".equals(parser.getString());
                }
                parser.skipChildren();
            }
            return up && parser.nextToken() == null;
        } catch (JacksonException notJson) {
            System.getLogger(HealthProbe.class.getName()).log(System.Logger.Level.DEBUG, "A health answer is no JSON ({0})", notJson.getClass().getSimpleName());
            return false;
        }
    }
}
