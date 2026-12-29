// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.net.InetAddress;
import java.util.Objects;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * A server that listens on loopback only: it does not verify calling OS users and relies on loopback binding to restrict access to processes on this machine.
 * Every listener the application opens is checked, not only the main one: {@code server.address}, and the actuator's {@code management.server.address}, which Boot applies when
 * {@code management.server.port} opens a listener of its own (the actuator endpoints, {@code shutdown} among them, are served there and not by the main server). An unset address
 * binds every interface and is refused like any other; a management port that is the main one, or negative (management over HTTP disabled), opens no listener of its own, so
 * only an address that is set must be loopback there.
 *
 * <p>An application registers this class as a bean and has its {@code main} add {@link Early}, so the check runs twice. {@link Early} checks as soon as the settings are read and before
 * any bean is made, so a refused start ends in a moment instead of after most of the start; the bean checks again when the context initializes it, in every context, also one that was not
 * started through {@code main}.
 */
public final class LoopbackBinding implements InitializingBean {
    private final Environment environment;
    private final String scope;

    /**
     * The settings are read from the environment: the actuator's own properties bean is not there in every context (a packaged image, for one).
     *
     * @param environment the settings of the application
     * @param scope       the words that end the message of a refusal, saying where loopback is required (for example "in this edition")
     */
    public LoopbackBinding(Environment environment, String scope) {
        this.environment = environment;
        this.scope = Objects.requireNonNull(scope, "scope");
    }

    /** The bean's check, as the context initializes it: a listener that is not on loopback ends the start here. */
    @Override
    public void afterPropertiesSet() {
        check(environment, scope);
    }

    /** The listener {@code main} adds: the check, once the environment holds every setting (after the post-processors that read the configuration files). */
    public static final class Early implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {
        private final String scope;

        /** @param scope the words that end the message of a refusal */
        public Early(String scope) {
            this.scope = Objects.requireNonNull(scope, "scope");
        }

        @Override
        public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
            check(event.getEnvironment(), scope);
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }
    }

    /** Refuses every listener of the settings in {@code environment} that is not on a loopback address. */
    public static void check(Environment environment, String scope) {
        Binder binder = Binder.get(environment);
        requireLoopback("server.address", scope, binder.bind("server.address", InetAddress.class).map(InetAddress::isLoopbackAddress).orElse(false));
        BindResult<InetAddress> management = binder.bind("management.server.address", InetAddress.class);
        if (management.isBound() || ManagementPortType.get(environment) == ManagementPortType.DIFFERENT) {
            requireLoopback("management.server.address", scope, management.map(InetAddress::isLoopbackAddress).orElse(false));
        }
    }

    /** An address that is not set binds every interface, and is refused like any address that is not loopback. */
    private static void requireLoopback(String setting, String scope, boolean loopback) {
        if (!loopback) {
            throw new IllegalStateException(setting + " must be a loopback address " + scope + ".");
        }
    }
}
