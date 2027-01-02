// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Pattern;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.jspecify.annotations.Nullable;

/**
 * A server on another computer as far as its clients can tell: HTTPS on the loopback address with a certificate of an authority of its own (made with the JDK's {@code keytool}), which
 * records each request (path, headers, and UTF-8 body) and answers what the test says. The certificate names {@code ip:127.0.0.1} unless the test asks for other names.
 *
 * <p>An answer that fails (an exception or an assertion thrown by the test's function) is answered with status 500 and fails the test when the server is closed, so that a client that
 * retries cannot hide it.
 */
public final class TlsStandIn implements AutoCloseable {
    private static final String DEFAULT_PASSWORD = "changeit";
    /** Six or more characters, as {@code keytool} asks; printable ASCII without quote and backslash, which every command line hands on as they are. */
    private static final Pattern STORE_PASSWORD = Pattern.compile("[\\x20-\\x7E&&[^\"\\\\]]{6,}");

    /**
     * One HTTP request captured by {@link TlsStandIn}.
     *
     * @param path request URI path
     * @param headers unmodifiable map of lower-cased header names to their ordered values
     * @param body UTF-8 request body
     */
    public record Received(String path, Map<String, List<String>> headers, String body) {
        /** Defensively copies headers with lower-cased keys for case-insensitive lookup. */
        public Received {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(headers, "headers");
            Objects.requireNonNull(body, "body");
            Map<String, List<String>> normalized = new LinkedHashMap<>();
            headers.forEach((name, values) -> normalized.put(name.toLowerCase(Locale.ROOT), List.copyOf(values)));
            headers = Collections.unmodifiableMap(normalized);
        }

        /**
         * Returns the first value of the named header (case-insensitive), or {@code null} when absent.
         *
         * @param name header name
         * @return first header value, or {@code null}
         */
        public @Nullable String header(String name) {
            Objects.requireNonNull(name, "name");
            List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
            return values == null || values.isEmpty() ? null : values.getFirst();
        }
    }

    /**
     * One HTTP reply returned by {@link TlsStandIn}.
     *
     * @param status HTTP status code
     * @param body UTF-8 JSON response body (empty for no body)
     */
    public record Reply(int status, String body) {
    }

    private final HttpsServer server;
    private final ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor();
    private final byte[] certificate;
    private final Path trustStore;
    private final String password;
    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    /** Requests received by this server in arrival order. */
    public final List<Received> received = new CopyOnWriteArrayList<>();

    /**
     * As {@link #TlsStandIn(Path, List, Function)} with a certificate that names {@code ip:127.0.0.1}.
     *
     * @param folder where the key store of the certificate is made
     * @param answers handler producing a {@link Reply} for each {@link Received} request
     * @throws IOException if certificate generation, key store reading, or server startup fails
     * @throws GeneralSecurityException if TLS context initialization fails
     * @throws InterruptedException if interrupted while waiting for {@code keytool}
     */
    public TlsStandIn(Path folder, Function<Received, Reply> answers) throws IOException, GeneralSecurityException, InterruptedException {
        this(folder, List.of("ip:127.0.0.1"), answers);
    }

    /**
     * Generates a self-signed certificate in {@code folder} and starts an HTTPS server on the loopback address answering requests via {@code answers}.
     *
     * @param folder where the key store of the certificate is made
     * @param subjectAlternativeNames the names of the certificate as {@code keytool} takes them ({@code dns:localhost}, {@code ip:127.0.0.1}); at least one
     * @param answers handler producing a {@link Reply} for each {@link Received} request
     * @throws IOException if certificate generation, key store reading, or server startup fails
     * @throws GeneralSecurityException if TLS context initialization fails
     * @throws InterruptedException if interrupted while waiting for {@code keytool}
     */
    public TlsStandIn(Path folder, List<String> subjectAlternativeNames, Function<Received, Reply> answers)
            throws IOException, GeneralSecurityException, InterruptedException {
        this(folder, subjectAlternativeNames, DEFAULT_PASSWORD, answers);
    }

    /**
     * As {@link #TlsStandIn(Path, List, Function)} with a password of the test for the key store, such as one of its own that the test then looks for in what a program logged.
     *
     * @param folder where the key store of the certificate is made
     * @param subjectAlternativeNames the names of the certificate as {@code keytool} takes them; at least one
     * @param storePassword the password of {@link #trustStore()}: six or more printable ASCII characters without quote and backslash; a test value, it is on the command line of {@code keytool}
     * @param answers handler producing a {@link Reply} for each {@link Received} request
     * @throws IOException if certificate generation, key store reading, or server startup fails
     * @throws GeneralSecurityException if TLS context initialization fails
     * @throws InterruptedException if interrupted while waiting for {@code keytool}
     * @throws IllegalArgumentException if there is no name, or the password is not one that {@code keytool} takes
     */
    public TlsStandIn(Path folder, List<String> subjectAlternativeNames, String storePassword, Function<Received, Reply> answers)
            throws IOException, GeneralSecurityException, InterruptedException {
        Objects.requireNonNull(folder, "folder");
        Objects.requireNonNull(answers, "answers");
        if (subjectAlternativeNames.isEmpty()) {
            throw new IllegalArgumentException("the certificate needs at least one name");
        }
        if (!STORE_PASSWORD.matcher(storePassword).matches()) {
            // The value is not in the message.
            throw new IllegalArgumentException("the password of the key store is six or more printable ASCII characters, without quote and backslash");
        }
        this.password = storePassword;
        HttpsServer started = null;
        try {
            // keytool gets the name and not the path: a path with a letter outside the code page of the machine is not taken from its command line.
            String storeName = "stand-in.p12";
            Path store = folder.resolve(storeName);
            this.trustStore = store;
            Process keytool = new ProcessBuilder(keytoolExecutable().toString(), "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1",
                    "-alias", "server", "-dname", "CN=localhost", "-ext", "SAN=" + String.join(",", subjectAlternativeNames), "-validity", "2", "-storetype", "PKCS12", "-keystore", storeName,
                    "-storepass", password, "-keypass", password).directory(folder.toFile()).redirectErrorStream(true).redirectOutput(folder.resolve("keytool.out").toFile()).start();
            try {
                if (!keytool.waitFor(60, TimeUnit.SECONDS) || keytool.exitValue() != 0) {
                    keytool.destroyForcibly();
                    // Decoded leniently, which Files.readString does not do: the console text is in the code page of the machine.
                    byte[] said = Files.readAllBytes(folder.resolve("keytool.out"));
                    throw new IOException("keytool made no key: " + new String(said, Charset.forName(System.getProperty("native.encoding"))));
                }
            } catch (Throwable failure) {
                keytool.destroyForcibly();
                throw failure;
            }
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(store)) {
                keys.load(in, password.toCharArray());
            }
            certificate = keys.getCertificate("server").getEncoded();
            KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            managers.init(keys, password.toCharArray());
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(managers.getKeyManagers(), null, null);
            started = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            started.setHttpsConfigurator(new HttpsConfigurator(context));
            started.setExecutor(requests);
            started.createContext("/", exchange -> {
                try (exchange) {
                    Received request = new Received(exchange.getRequestURI().getPath(), exchange.getRequestHeaders(),
                            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    received.add(request);
                    Reply reply = answer(answers, request);
                    byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                }
            });
            started.start();
            server = started;
        } catch (Throwable failure) {
            if (started != null) {
                started.stop(0);
            }
            requests.shutdownNow();
            throw failure;
        }
    }

    /** The test's answer; what it throws is kept for {@link #close()} and answered as a server error. */
    private Reply answer(Function<Received, Reply> answers, Received request) {
        try {
            return Objects.requireNonNull(answers.apply(request), "the answer");
        } catch (Throwable failure) {
            failures.add(failure);
            return new Reply(500, "");
        }
    }

    /**
     * Returns the port the server listens on.
     *
     * @return the bound loopback port
     */
    public int port() {
        return server.getAddress().getPort();
    }

    /**
     * The PKCS12 key store of the server, which a client may load as its trust store.
     *
     * @return path of the store
     */
    public Path trustStore() {
        return trustStore;
    }

    /**
     * The password of {@link #trustStore()}, a new array each time.
     *
     * @return the password
     */
    public char[] trustStorePassword() {
        return password.toCharArray();
    }

    /**
     * A TLS context of a client that trusts the certificate of this server and no other.
     *
     * @return the context
     * @throws GeneralSecurityException if the context cannot be made
     * @throws IOException if the empty key store cannot be made
     */
    public SSLContext trustingClient() throws GeneralSecurityException, IOException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        trusted.setCertificateEntry("server", CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(certificate)));
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trusted);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return context;
    }

    /**
     * Returns the base HTTPS URL ({@code https://127.0.0.1:<port>}) of this stand-in server.
     *
     * @return loopback HTTPS base URL including the bound port
     */
    public String base() {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * Writes the server certificate as a PEM file that clients can trust.
     *
     * @param file destination PEM path
     * @return {@code file}
     * @throws IOException if writing fails
     */
    public Path writeAuthority(Path file) throws IOException {
        String pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(certificate) + "\n-----END CERTIFICATE-----\n";
        return Files.writeString(file, pem);
    }

    /**
     * Stops the HTTPS server and awaits termination of request worker threads.
     *
     * @throws AssertionError if an answer of the test failed
     */
    @Override
    public void close() {
        server.stop(0);
        requests.shutdownNow();
        try {
            if (!requests.awaitTermination(5, TimeUnit.SECONDS)) {
                requests.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        Failures.report("the answers of the stand-in server", failures);
    }

    static Path keytoolExecutable() {
        return keytoolExecutable(Path.of(System.getProperty("java.home"), "bin"));
    }

    static Path keytoolExecutable(Path bin) {
        Path plain = bin.resolve("keytool");
        if (Files.isRegularFile(plain)) {
            return plain;
        }
        Path exe = bin.resolve("keytool.exe");
        if (Files.isRegularFile(exe)) {
            return exe;
        }
        throw new IllegalStateException("keytool executable was not found in " + bin);
    }
}
