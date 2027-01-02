// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.jspecify.annotations.Nullable;

/**
 * Which certificates HTTP clients trust and present, and through which proxy they go, as another process has set it up with the system properties of Java: a program that runs a
 * command for a caller gets the properties of the caller with the call, and what is set up here has the meaning that Java gives them, for the requests of that call only. Inside
 * {@link #during}, on its thread, {@link #client} and {@link #applyTo} are those of the call.
 *
 * <p>The properties are {@code javax.net.ssl.trustStore} and {@code javax.net.ssl.keyStore}, each with {@code Type}, {@code Provider} and {@code Password}, and {@code proxyHost},
 * {@code proxyPort} (plain, {@code http.} and {@code https.}) and {@code http.nonProxyHosts}. {@code java.net.useSystemProxies} cannot be had for one call, as Java reads it once.
 */
public final class CallerNetwork {
    private static final String TRUST_STORE = "javax.net.ssl.trustStore";
    private static final String KEY_STORE = "javax.net.ssl.keyStore";
    /** The name of a store that is no file, such as the one of Windows. */
    private static final String NO_FILE = "NONE";
    /** What Java trusts when nothing is given. */
    private static final Path CERTIFICATES_OF_JAVA = Path.of(System.getProperty("java.home"), "lib", "security", "cacerts");
    private static final ScopedValue<OfTheCall> OF_THE_CALL = ScopedValue.newInstance();

    private final @Nullable SSLContext tls;
    private final @Nullable ProxySelector proxies;
    private final Duration connectTimeout;

    private CallerNetwork(@Nullable SSLContext tls, @Nullable ProxySelector proxies, Duration connectTimeout) {
        this.tls = tls;
        this.proxies = proxies;
        this.connectTimeout = connectTimeout;
    }

    /** What is bound while a command runs: the settings and the client made of them. */
    private record OfTheCall(CallerNetwork network, HttpClient client) {
    }

    /**
     * The connections as the process that has these system properties would make them. The stores are read now.
     *
     * @param properties the system properties of the caller
     * @param folder the working folder of the caller, against which the file of a store is resolved
     * @param connectTimeout how long a connection of the client of a call may take to open
     * @return the connections
     * @throws KeyStoreUnusableException when a store cannot be used
     * @throws IllegalArgumentException when {@code connectTimeout} is not positive
     */
    public static CallerNetwork of(Map<String, String> properties, Path folder, Duration connectTimeout) {
        Objects.requireNonNull(folder, "folder");
        if (connectTimeout.isNegative() || connectTimeout.isZero()) {
            throw new IllegalArgumentException("connectTimeout must be positive");
        }
        Map<String, String> given = Map.copyOf(properties);
        boolean stores = isGiven(TRUST_STORE, given) || isGiven(KEY_STORE, given);
        return new CallerNetwork(stores ? tls(given, folder) : null, Proxies.givenIn(given) ? new Proxies(given) : null, connectTimeout);
    }

    /**
     * Runs a command with these connections. When the caller has given no store and no proxy, the command runs with those of this process. Otherwise it has a client of its own,
     * which follows no redirect and is shut down when the command returns: what is still on its way then is for nobody.
     *
     * @param command what runs, on this thread
     */
    public void during(Runnable command) {
        Objects.requireNonNull(command, "command");
        if (tls == null && proxies == null) {
            command.run();
            return;
        }
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER);
        setUp(builder);
        HttpClient client = builder.build();
        try {
            ScopedValue.where(OF_THE_CALL, new OfTheCall(this, client)).run(command);
        } finally {
            client.shutdownNow();
        }
    }

    /**
     * The client for the requests of the command that runs on this thread.
     *
     * @param ofThisProcess the client of this process
     * @return the client of the call, or {@code ofThisProcess} when no caller has given connections
     */
    public static HttpClient client(HttpClient ofThisProcess) {
        return OF_THE_CALL.isBound() ? OF_THE_CALL.get().client() : Objects.requireNonNull(ofThisProcess, "ofThisProcess");
    }

    /**
     * Sets a client that other code builds up for the connections of the command that runs on this thread; does nothing when no caller has given any.
     *
     * @param builder the builder to set up
     */
    public static void applyTo(HttpClient.Builder builder) {
        Objects.requireNonNull(builder, "builder");
        if (OF_THE_CALL.isBound()) {
            OF_THE_CALL.get().network().setUp(builder);
        }
    }

    private void setUp(HttpClient.Builder builder) {
        if (tls != null) {
            builder.sslContext(tls);
        }
        if (proxies != null) {
            builder.proxy(proxies);
        }
    }

    private static SSLContext tls(Map<String, String> properties, Path folder) {
        KeyStore trusted = store(TRUST_STORE, properties, folder);
        KeyStore own = store(KEY_STORE, properties, folder);
        String password = properties.get(KEY_STORE + "Password");
        try {
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(own, password == null ? null : password.toCharArray());
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(trusted);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
            return context;
        } catch (GeneralSecurityException unusable) {
            throw new KeyStoreUnusableException(KEY_STORE, unusable);
        }
    }

    /** The store of these properties, or null when none of them is given. */
    private static @Nullable KeyStore store(String property, Map<String, String> properties, Path folder) {
        if (!isGiven(property, properties)) {
            return null;
        }
        String type = properties.getOrDefault(property + "Type", KeyStore.getDefaultType());
        String provider = properties.get(property + "Provider");
        String password = properties.get(property + "Password");
        try {
            KeyStore store = provider == null ? KeyStore.getInstance(type) : KeyStore.getInstance(type, provider);
            Path file = file(property, properties, folder);
            try (InputStream content = file == null ? null : Files.newInputStream(file)) {
                store.load(content, password == null || password.isEmpty() ? null : password.toCharArray());
            }
            return store;
        } catch (IOException | GeneralSecurityException | InvalidPathException unusable) {
            throw new KeyStoreUnusableException(property, unusable);
        }
    }

    /** The file of the store, if it has one. A trust store that is not there is the one of Java, as it is for Java itself. */
    private static @Nullable Path file(String property, Map<String, String> properties, Path folder) {
        String given = properties.getOrDefault(property, "");
        if (NO_FILE.equals(given)) {
            return null;
        }
        Path file = given.isEmpty() ? null : folder.resolve(given);
        if (TRUST_STORE.equals(property) && (file == null || !Files.isReadable(file))) {
            return CERTIFICATES_OF_JAVA;
        }
        return file;
    }

    /** Whether one of the four properties of a store is given: its file, its type, its provider or its password. */
    private static boolean isGiven(String property, Map<String, String> properties) {
        return Stream.of("", "Type", "Provider", "Password").anyMatch(part -> properties.containsKey(property + part));
    }

    /** The proxy of an address by the proxy properties of Java (java.base, Networking Properties). */
    private static final class Proxies extends ProxySelector {
        /** The property names of the proxy of a scheme start with its name, and those of the one for every scheme with this. */
        private static final String ANY = "proxy";
        /** What Java never sends to a proxy, unless {@code http.nonProxyHosts} is given empty. */
        private static final String LOCAL = "localhost|127.*|[::1]|0.0.0.0|[::0]";
        private static final Pattern PORT = Pattern.compile("\\d{1,5}");
        private static final int MAX_PORT = 65_535;

        private final Map<String, String> properties;

        Proxies(Map<String, String> properties) {
            this.properties = properties;
        }

        static boolean givenIn(Map<String, String> properties) {
            return Stream.of("http." + ANY, "https." + ANY, ANY).anyMatch(kind -> !properties.getOrDefault(kind + "Host", "").isEmpty());
        }

        @Override
        public List<Proxy> select(URI address) {
            String scheme = address.getScheme().toLowerCase(Locale.ROOT);
            String ofScheme = scheme + "." + ANY;
            for (String kind : List.of(ofScheme, ANY)) {
                String host = properties.getOrDefault(kind + "Host", "");
                if (!host.isEmpty()) {
                    return List.of(isDirect(address.getHost()) ? Proxy.NO_PROXY : new Proxy(Proxy.Type.HTTP,
                            InetSocketAddress.createUnresolved(host, port(scheme, ofScheme, ANY))));
                }
            }
            return List.of(Proxy.NO_PROXY);
        }

        private boolean isDirect(String host) {
            String given = properties.get("http.nonProxyHosts");
            if (given != null && given.isEmpty()) {
                return false;
            }
            String patterns = given == null ? LOCAL : given + "|" + LOCAL;
            String name = host.toLowerCase(Locale.ROOT);
            return Arrays.stream(patterns.toLowerCase(Locale.ROOT).split("\\|")).anyMatch(pattern -> matches(pattern, name));
        }

        /** Whether the name is the pattern, in which {@code *} stands for any characters. */
        private static boolean matches(String pattern, String name) {
            return name.matches(Arrays.stream(pattern.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining(".*")));
        }

        /** The port of the first of these kinds that has one, else the port of the scheme. A number that is no port is none given. */
        private int port(String scheme, String... kinds) {
            return Stream.of(kinds).map(kind -> properties.getOrDefault(kind + "Port", "")).filter(port -> PORT.matcher(port).matches())
                    .map(Integer::valueOf).filter(port -> port > 0 && port <= MAX_PORT).findFirst()
                    .orElse("https".equals(scheme) ? 443 : 80);
        }

        @Override
        public void connectFailed(URI address, SocketAddress proxy, IOException failure) {
            // the client reports the failure, and there is no other proxy to try
        }
    }
}
