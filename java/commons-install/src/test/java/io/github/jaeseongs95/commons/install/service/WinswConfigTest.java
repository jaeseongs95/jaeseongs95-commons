// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The bytes of a WinSW configuration. */
@VeridgerKind("UNIT")
class WinswConfigTest {

    private static final List<Duration> DELAYS = List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofSeconds(60));

    private static WinswConfig config(String name, String description, String executable, String arguments, Duration reset) {
        return new WinswConfig("Written by acme (install.cmd). Do not edit.", "acme", name, description, executable, arguments, "C:\\ProgramData\\acme\\logs",
                10240, 8, DELAYS, reset);
    }

    // TODO-CASE the WinSW configuration of a service is these bytes
    @Test
    void theConfiguration() {
        WinswConfig config = config("acme", "acme: the server", "C:\\Program Files\\Java\\bin\\java.exe", "-jar a.jar", Duration.ofHours(1));

        assertThat(config.xml()).isEqualTo("""
                <!-- Written by acme (install.cmd). Do not edit. -->
                <service>
                  <id>acme</id>
                  <name>acme</name>
                  <description>acme: the server</description>
                  <executable>C:\\Program Files\\Java\\bin\\java.exe</executable>
                  <arguments>-jar a.jar</arguments>
                  <startmode>Automatic</startmode>
                  <logpath>C:\\ProgramData\\acme\\logs</logpath>
                  <log mode="roll-by-size">
                    <sizeThreshold>10240</sizeThreshold>
                    <keepFiles>8</keepFiles>
                  </log>
                  <onfailure action="restart" delay="10 sec"/>
                  <onfailure action="restart" delay="30 sec"/>
                  <onfailure action="restart" delay="60 sec"/>
                  <resetfailure>1 hour</resetfailure>
                </service>
                """);
    }

    // TODO-CASE every value of a WinSW configuration is XML text and the comment cannot end early
    @Test
    void everyValueIsText() {
        String odd = "&<>\"'";
        String escaped = "&amp;&lt;&gt;&quot;&apos;";

        assertThat(config(odd, odd, odd, odd, Duration.ofSeconds(90)).xml()).contains("<name>" + escaped + "</name>", "<description>" + escaped + "</description>",
                "<executable>" + escaped + "</executable>", "<arguments>" + escaped + "</arguments>", "<resetfailure>90 sec</resetfailure>");
        assertThatThrownBy(() -> new WinswConfig("a --> <x/>", "acme", "n", "d", "e", "a", "l", 1, 1, DELAYS, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WinswConfig("c", "a<b", "n", "d", "e", "a", "l", 1, 1, DELAYS, Duration.ofHours(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> config("acme", "a\nb", "e", "a", Duration.ofHours(1)).xml()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> config("acme", "d", "e", "a", Duration.ofMillis(1500))).isInstanceOf(IllegalArgumentException.class);
    }
}
