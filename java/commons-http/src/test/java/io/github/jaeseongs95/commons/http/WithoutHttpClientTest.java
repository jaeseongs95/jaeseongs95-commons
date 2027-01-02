// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.ChildJvm;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Apache HttpClient is optional: without it on the class path every other class of the package loads and works. */
@VeridgerKind("UNIT")
class WithoutHttpClientTest {
    private static final Pattern APACHE = Pattern.compile("http(client5|core5)");

    @Test
    @VeridgerCase("CF-TC-UNIT-0420")
    void theOtherClassesNeedNoApacheHttpClient() throws IOException, InterruptedException {
        String classpath = Arrays.stream(System.getProperty("java.class.path").split(Pattern.quote(File.pathSeparator)))
                .filter(entry -> !APACHE.matcher(Path.of(entry).getFileName().toString()).find())
                .collect(Collectors.joining(File.pathSeparator));

        ChildJvm.Result result = ChildJvm.running(Probe.class).classpath(classpath).run();

        assertEquals(0, result.exitCode(), result.output());
    }

    /** Uses the classes in a JVM of its own. */
    static final class Probe {
        private Probe() {
        }

        public static void main(String[] args) throws Exception {
            try {
                Class.forName("org.apache.hc.client5.http.DnsResolver");
                throw new AssertionError("Apache HttpClient is on the class path");
            } catch (ClassNotFoundException expected) {
                // the class path of this JVM has no Apache HttpClient
            }
            Deadline.after(Duration.ofSeconds(1)).remaining();
            if (PublicAddresses.isPublic(InetAddress.getLoopbackAddress())) {
                throw new AssertionError("loopback is not public");
            }
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
            new HeaderTimeoutHttpClient(client, Duration.ofSeconds(1)).followRedirects();
            CallerNetwork.of(Map.of(), Path.of("."), Duration.ofSeconds(1)).during(() -> CallerNetwork.client(client));
            BoundedDownloader downloader = new BoundedDownloader(client, new BoundedDownloader.Policy(BoundedDownloader.UriRule.https(Set.of("a.invalid")), 0,
                    Duration.ofSeconds(1), null, Map.of()));
            try {
                downloader.bytes(URI.create("https://b.invalid/"), 1);
                throw new AssertionError("a host that is not allowed");
            } catch (DownloadException refused) {
                if (refused.reason() != DownloadException.Reason.DISALLOWED_HOST) {
                    throw refused;
                }
            }
        }
    }
}
