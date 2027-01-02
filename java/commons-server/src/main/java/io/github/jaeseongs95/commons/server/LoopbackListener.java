// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Objects;
import java.util.function.BiFunction;

import org.springframework.boot.web.server.ConfigurableWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * A server that listens on one loopback address and that no setting can change: the address is set on the web server factory after every other customizer has run
 * ({@link Ordered#LOWEST_PRECEDENCE}), so {@code server.address} in a settings file, on the command line or in the environment has no effect. Where {@link LoopbackBinding} checks an address
 * the operator chose, this class decides it. It covers the main web server only: other connectors or servers that the application opens are the application's own.
 *
 * <p>A management port of its own would be a second listener that this customizer does not reach (the management server is a child context), so the {@link ManagementPort} policy says
 * what to do with one.
 *
 * <p>Needs {@code org.springframework.boot:spring-boot-web-server}, which this module does not bring. An application registers a subclass or an instance as a bean.
 *
 * @see <a href="https://docs.spring.io/spring-boot/reference/web/servlet.html#web.servlet.embedded-container.customizing">Spring Boot: customizing embedded servers</a>
 */
public class LoopbackListener implements WebServerFactoryCustomizer<ConfigurableWebServerFactory>, Ordered {
    /** What a management port of its own means. */
    public enum ManagementPort {
        /** The actuator shares the port of the server; another port is refused. */
        SAME_ONLY,
        /** Another port is allowed when {@code management.server.address} is set to a loopback address. */
        SEPARATE_ON_LOOPBACK
    }

    private final Environment environment;
    private final InetAddress address;
    private final ManagementPort policy;
    private final BiFunction<String, String, RuntimeException> refusal;

    /**
     * A listener on {@code address}.
     *
     * @param environment the settings of the application, where the ports are read
     * @param address the loopback address to listen on
     * @param policy what a management port of its own means
     * @param refusal makes the failure of a start whose actuator would listen where it may not, from the management port and the server port as text
     * @throws NullPointerException when an argument is null
     * @throws IllegalArgumentException when {@code address} is not a loopback address
     */
    public LoopbackListener(Environment environment, InetAddress address, ManagementPort policy, BiFunction<String, String, RuntimeException> refusal) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.address = Objects.requireNonNull(address, "address");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.refusal = Objects.requireNonNull(refusal, "refusal");
        if (!address.isLoopbackAddress()) {
            throw new IllegalArgumentException("A loopback address is required: " + address);
        }
    }

    /**
     * {@code 127.0.0.1}, without a lookup.
     *
     * @return the IPv4 loopback address
     */
    public static InetAddress ipv4Loopback() {
        try {
            return InetAddress.getByAddress("localhost", new byte[] {127, 0, 0, 1});
        } catch (UnknownHostException cause) {
            throw new IllegalStateException("The loopback address has four bytes.", cause);
        }
    }

    @Override
    public void customize(ConfigurableWebServerFactory factory) {
        if (LoopbackBinding.opensItsOwnListener(environment) && !separateAllowed()) {
            throw refusal.apply(String.valueOf(environment.getProperty("management.server.port", Integer.class)),
                    String.valueOf(environment.getProperty("server.port", Integer.class, 8080)));
        }
        factory.setAddress(address);
    }

    private boolean separateAllowed() {
        if (policy != ManagementPort.SEPARATE_ON_LOOPBACK) {
            return false;
        }
        InetAddress management = LoopbackBinding.managementAddress(environment);
        return management != null && management.isLoopbackAddress();
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
