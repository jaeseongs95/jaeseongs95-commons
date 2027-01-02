// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Parallel;

/** A server that Boot starts with the listener listens on loopback only, although its settings ask for every interface. */
@VeridgerKind("INT")
class LoopbackListenerSocketTest {
    private static final int CONNECT_MILLIS = 2_000;

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(TomcatServletWebServerAutoConfiguration.class)
    static class Server {
        @Bean
        LoopbackListener loopbackListener(Environment environment) {
            return new LoopbackListener(environment, LoopbackListener.ipv4Loopback(), LoopbackListener.ManagementPort.SAME_ONLY,
                    (management, server) -> new IllegalStateException(management + "/" + server));
        }
    }

    // TODO-CASE A server started with server.address=0.0.0.0 accepts a connection on 127.0.0.1 and refuses one on every other address of the host.
    @Test
    void onlyLoopbackAccepts() throws IOException, InterruptedException {
        SpringApplication application = new SpringApplication(Server.class);
        application.setWebApplicationType(WebApplicationType.SERVLET);
        try (ConfigurableApplicationContext context = application.run("--server.address=0.0.0.0", "--server.port=0")) {
            TomcatWebServer server = (TomcatWebServer) Objects.requireNonNull(((WebServerApplicationContext) context).getWebServer());
            assertThat(server.getTomcat().getConnector().getProperty("address")).isEqualTo(LoopbackListener.ipv4Loopback());
            connect(LoopbackListener.ipv4Loopback(), server.getPort());

            List<InetAddress> others = otherAddresses();
            assumeFalse(others.isEmpty(), "this host has no IPv4 address besides loopback: the refusal on another address cannot be tried");
            List<Callable<InetAddress>> connections = others.stream().<Callable<InetAddress>>map(address -> () -> connect(address, server.getPort())).toList();
            // All at once: a refused connection is tried again for about as long as the time limit on some systems.
            assertThat(Parallel.all(connections, Duration.ofSeconds(60))).allSatisfy(attempt -> assertThat(attempt.failure()).as("%s", others).isInstanceOf(IOException.class));
        }
    }

    private static InetAddress connect(InetAddress address, int port) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), CONNECT_MILLIS);
        }
        return address;
    }

    private static List<InetAddress> otherAddresses() throws SocketException {
        return NetworkInterface.networkInterfaces().filter(LoopbackListenerSocketTest::isUp).flatMap(NetworkInterface::inetAddresses)
                .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress() && !address.isLinkLocalAddress()).toList();
    }

    private static boolean isUp(NetworkInterface network) {
        try {
            return network.isUp() && !network.isLoopback();
        } catch (SocketException gone) {
            throw new IllegalStateException("The state of " + network + " cannot be read", gone);
        }
    }
}
