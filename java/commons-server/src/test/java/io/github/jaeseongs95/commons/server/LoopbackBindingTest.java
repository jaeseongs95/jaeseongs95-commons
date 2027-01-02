// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static io.github.jaeseongs95.commons.server.Nulls.nullValue;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.support.EnvironmentPostProcessorApplicationListener;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The server is protected by where it listens: it starts only when every listener it opens is on a loopback address, and nothing else keeps a connection out. The settings are Boot's own, read from the environment: {@code server.address},
 * {@code server.port}, {@code management.server.address} and {@code management.server.port}; the address an unset setting gives is null. The same check runs in the bean and in the
 * listener the server's {@code main} adds, which refuses before any bean is made.
 *
 * <pre>
 * main listener          server.address loopback: accepted; any other address, and no address at all (every interface): refused
 * management shares  management.server.port not set, the main port, or negative (management over HTTP off): no listener of its own, so an unset address is accepted
 * management apart   a management.server.port that is another port (or 0, a free one) opens a listener of its own: its management.server.address must be loopback,
 *                        and an unset one binds every interface and is refused
 * management address a management.server.address that is set is checked whichever port it goes with
 * before the beans   the listener of main, given the prepared environment: refuses what the bean refuses, accepts what it accepts, and runs after Boot's own listeners
 *                        (the one that reads the configuration files among them)
 * </pre>
 */
@VeridgerKind("SEC")
class LoopbackBindingTest {
    private static final String SCOPE = "for this server";

    private static MockEnvironment settings(@Nullable String serverAddress, @Nullable Integer serverPort, @Nullable Integer managementPort, @Nullable String managementAddress) {
        Map<String, Object> settings = new HashMap<>();
        if (serverAddress != null) {
            settings.put("server.address", serverAddress);
        }
        if (serverPort != null) {
            settings.put("server.port", serverPort);
        }
        if (managementPort != null) {
            settings.put("management.server.port", managementPort);
        }
        if (managementAddress != null) {
            settings.put("management.server.address", managementAddress);
        }
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings", settings));
        return environment;
    }

    /** The bean's check, as the context runs it when it initializes the bean. */
    private static void binding(@Nullable String serverAddress, @Nullable Integer serverPort, @Nullable Integer managementPort, @Nullable String managementAddress) {
        new LoopbackBinding(settings(serverAddress, serverPort, managementPort, managementAddress), SCOPE).afterPropertiesSet();
    }

    /** The listener of {@code main}, given the environment as Boot hands it over once the settings are read. */
    private static void early(@Nullable String serverAddress, @Nullable Integer serverPort, @Nullable Integer managementPort, @Nullable String managementAddress) {
        new LoopbackBinding.Early(SCOPE).onApplicationEvent(new ApplicationEnvironmentPreparedEvent(new DefaultBootstrapContext(), new SpringApplication(), new String[0],
                settings(serverAddress, serverPort, managementPort, managementAddress)));
    }

    private static void assertRefused(String setting, org.junit.jupiter.api.function.Executable start) {
        IllegalStateException refused = assertThrows(IllegalStateException.class, start);
        assertTrue(refused.getMessage().contains(setting), refused.getMessage());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0133")
    @ValueSource(strings = {"127.0.0.1", "127.0.0.2", "localhost", "::1"})
    void aLoopbackAddressIsAccepted(String address) {
        assertDoesNotThrow(() -> binding(address, 12345, null, null));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0134")
    @ValueSource(strings = {"0.0.0.0", "::", "192.168.0.10", "10.1.2.3", "203.0.113.7"})
    void anAddressThatIsNotLoopbackRefusesTheStart(String address) {
        assertRefused("server.address", () -> binding(address, 12345, null, null));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0135")
    void anAddressThatIsNotLoopbackIsRefusedAlsoWhenManagementListensOnLoopback() {
        assertRefused("server.address", () -> binding("192.168.0.10", 12345, 9090, "127.0.0.1"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0136")
    void noAddressAtAllBindsEveryInterfaceAndRefusesTheStart() {
        assertRefused("server.address", () -> new LoopbackBinding(new MockEnvironment(), SCOPE).afterPropertiesSet());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0137")
    void aManagementPortThatIsNotSetTheMainOneOrNegativeOpensNoListenerAndNeedsNoAddress() {
        assertDoesNotThrow(() -> binding("127.0.0.1", 12345, null, null));
        assertDoesNotThrow(() -> binding("127.0.0.1", 12345, 12345, null));
        assertDoesNotThrow(() -> binding("127.0.0.1", 12345, -1, null));
    }

    /** The server's port is the operating system's choice at each start ({@code server.port: 0}); where it listens is still the address that is checked, whatever the port. */
    @Test
    @VeridgerCase("CF-TC-SEC-0138")
    void aMainPortOfZeroLetsTheSystemChooseAndIsCheckedByItsAddressLikeAnyOther() {
        binding("127.0.0.1", 0, null, null);
        assertRefused("server.address", () -> binding("192.168.0.10", 0, null, null));
        assertRefused("management.server.address", () -> binding("127.0.0.1", 0, 9090, null));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0139")
    void theMainPortDefaultsToBootsAndTheManagementPortIsComparedWithIt() {
        binding("127.0.0.1", null, 8080, null);
        assertRefused("management.server.address", () -> binding("127.0.0.1", null, 9090, null));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0140")
    void aManagementPortOfItsOwnWithNoAddressBindsEveryInterfaceAndRefusesTheStart() {
        assertRefused("management.server.address", () -> binding("127.0.0.1", 12345, 9090, null));
        assertRefused("management.server.address", () -> binding("127.0.0.1", 12345, 0, null));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0141")
    @ValueSource(strings = {"0.0.0.0", "::", "192.168.0.10", "203.0.113.7"})
    void aManagementPortOfItsOwnOnAnAddressThatIsNotLoopbackRefusesTheStart(String address) {
        assertRefused("management.server.address", () -> binding("127.0.0.1", 12345, 9090, address));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0142")
    @ValueSource(strings = {"127.0.0.1", "127.0.0.2", "localhost", "::1"})
    void aManagementPortOfItsOwnOnALoopbackAddressIsAccepted(String address) {
        assertDoesNotThrow(() -> binding("127.0.0.1", 12345, 9090, address));
        assertDoesNotThrow(() -> binding("127.0.0.1", 12345, 0, address));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0143")
    void aManagementAddressThatIsSetIsCheckedWhicheverPortItGoesWith() {
        assertRefused("management.server.address", () -> binding("127.0.0.1", 12345, null, "192.168.0.10"));
        assertRefused("management.server.address", () -> binding("127.0.0.1", 12345, 12345, "0.0.0.0"));
        binding("127.0.0.1", 12345, null, "127.0.0.1");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0144")
    void theListenerOfMainRefusesWhatTheBeanRefusesBeforeAnyBeanIsMade() {
        assertRefused("server.address", () -> early("0.0.0.0", 12345, null, null));
        assertRefused("server.address", () -> early(null, 12345, null, null));
        assertRefused("management.server.address", () -> early("127.0.0.1", 12345, 9090, null));
        assertRefused("management.server.address", () -> early("127.0.0.1", 12345, null, "192.168.0.10"));
        assertDoesNotThrow(() -> early("127.0.0.1", 0, null, null));
        assertDoesNotThrow(() -> early("::1", 12345, 9090, "127.0.0.1"));
    }

    // TODO-CASE The check refuses a missing environment and a missing scope.
    @Test
    void theCheckNeedsTheEnvironmentAndTheScope() {
        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(nullValue(), "in test"));
        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(new MockEnvironment(), nullValue()));
    }

    /** Boot reads the configuration files in a listener of the same event (its environment post-processors); the check must see what they read. */
    @Test
    @VeridgerCase("CF-TC-SEC-0145")
    void theListenerOfMainRunsAfterBootsListenerThatReadsTheConfigurationFiles() {
        assertTrue(new LoopbackBinding.Early(SCOPE).getOrder() > new EnvironmentPostProcessorApplicationListener().getOrder());
    }
}
