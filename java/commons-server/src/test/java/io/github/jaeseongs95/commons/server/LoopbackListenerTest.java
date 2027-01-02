// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.Serial;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.ConfigurableWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.mock.env.MockEnvironment;
import org.veridger.adapter.junit5.VeridgerKind;

/** The listener sets its loopback address after every other customizer, and judges a management port of its own by its policy. */
@VeridgerKind("SEC")
class LoopbackListenerTest {
    private static final class Refused extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        Refused(String management, String server) {
            super(management + "/" + server);
        }
    }

    private final List<InetAddress> addresses = new ArrayList<>();
    private final ConfigurableWebServerFactory factory = (ConfigurableWebServerFactory) Proxy.newProxyInstance(
            ConfigurableWebServerFactory.class.getClassLoader(), new Class<?>[] {ConfigurableWebServerFactory.class}, (_, method, arguments) -> {
                if (method.getName().equals("setAddress")) {
                    addresses.add((InetAddress) arguments[0]);
                }
                return null;
            });

    private static LoopbackListener listener(MockEnvironment environment, LoopbackListener.ManagementPort policy) {
        return new LoopbackListener(environment, LoopbackListener.ipv4Loopback(), policy, Refused::new);
    }

    // TODO-CASE Whatever address a setting gives, the listener sets 127.0.0.1 last.
    @Test
    void theListenerIsLastAndSetsLoopback() throws Exception {
        LoopbackListener listener = listener(new MockEnvironment(), LoopbackListener.ManagementPort.SAME_ONLY);
        for (String configured : List.of("0.0.0.0", "::", "192.0.2.1")) {
            InetAddress set = InetAddress.getByName(configured);
            // A customizer at an earlier order, as the one of Boot that applies server.address.
            record Setting(InetAddress address) implements WebServerFactoryCustomizer<ConfigurableWebServerFactory>, Ordered {
                @Override
                public void customize(ConfigurableWebServerFactory target) {
                    target.setAddress(address);
                }

                @Override
                public int getOrder() {
                    return 0;
                }
            }
            List<WebServerFactoryCustomizer<ConfigurableWebServerFactory>> customizers = new ArrayList<>(List.of(listener, new Setting(set)));
            AnnotationAwareOrderComparator.sort(customizers);
            addresses.clear();

            customizers.forEach(customizer -> customizer.customize(factory));

            assertThat(addresses).containsExactly(set, LoopbackListener.ipv4Loopback());
        }
        assertThat(listener.getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
        assertThat(LoopbackListener.ipv4Loopback().getAddress()).containsExactly((byte) 127, 0, 0, 1);
    }

    // TODO-CASE With SAME_ONLY no port, the server's own or -1 is accepted; another port or 0 refuses the start with both ports.
    @Test
    void aManagementPortOfItsOwnIsRefused() {
        for (MockEnvironment accepted : List.of(new MockEnvironment().withProperty("server.port", "8765"),
                new MockEnvironment().withProperty("server.port", "8765").withProperty("management.server.port", "8765"),
                new MockEnvironment().withProperty("server.port", "8765").withProperty("management.server.port", "-1"), new MockEnvironment())) {
            listener(accepted, LoopbackListener.ManagementPort.SAME_ONLY).customize(factory);
        }
        assertThat(addresses).hasSize(4);

        MockEnvironment free = new MockEnvironment().withProperty("server.port", "0").withProperty("management.server.port", "0");
        assertThatThrownBy(() -> listener(free, LoopbackListener.ManagementPort.SAME_ONLY).customize(factory)).as("two free ports are two ports").isInstanceOf(Refused.class);
        MockEnvironment separate = new MockEnvironment().withProperty("server.port", "8765").withProperty("management.server.port", "9000")
                .withProperty("management.server.address", "127.0.0.1");
        assertThatThrownBy(() -> listener(separate, LoopbackListener.ManagementPort.SAME_ONLY).customize(factory)).isInstanceOf(Refused.class).hasMessage("9000/8765");
        assertThat(addresses).as("a refused start sets nothing").hasSize(4);
    }

    // TODO-CASE With SEPARATE_ON_LOOPBACK a port of its own needs a loopback management address.
    @Test
    void aSeparateManagementPortNeedsALoopbackAddress() {
        MockEnvironment environment = new MockEnvironment().withProperty("management.server.port", "9000");
        LoopbackListener listener = listener(environment, LoopbackListener.ManagementPort.SEPARATE_ON_LOOPBACK);

        assertThatThrownBy(() -> listener.customize(factory)).isInstanceOf(Refused.class).hasMessage("9000/8080");
        environment.setProperty("management.server.address", "0.0.0.0");
        assertThatThrownBy(() -> listener.customize(factory)).isInstanceOf(Refused.class);
        environment.setProperty("management.server.address", "::1");
        listener.customize(factory);
        assertThat(addresses).hasSize(1);
    }

    // TODO-CASE An address that is not loopback is refused when the listener is made.
    @Test
    void onlyALoopbackAddressMakesAListener() throws Exception {
        InetAddress any = InetAddress.getByName("0.0.0.0");
        assertThatThrownBy(() -> new LoopbackListener(new MockEnvironment(), any, LoopbackListener.ManagementPort.SAME_ONLY, Refused::new))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
