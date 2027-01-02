// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** Services that are kept from starting, and given their start types again. */
@VeridgerKind("UNIT")
class ServiceStartHoldTest {

    /** The start types of the installed services, as {@code sc.exe} reports and changes them. */
    private final Map<String, String> services = new LinkedHashMap<>();
    private final List<String> refused = new ArrayList<>();

    @TempDir
    Path lib;

    private ToolAnswer sc(List<String> arguments) {
        String service = arguments.get(1);
        if (!services.containsKey(service)) {
            return new ToolAnswer(1060, "", "", false);
        }
        if ("config".equals(arguments.getFirst())) {
            if (refused.contains(service)) {
                return new ToolAnswer(5, "", "", false);
            }
            services.put(service, Map.of("auto", "2   AUTO_START", "delayed-auto", "2   AUTO_START  (DELAYED)", "demand", "3   DEMAND_START", "disabled", "4   DISABLED")
                    .get(arguments.get(3)));
            return new ToolAnswer(0, "", "", false);
        }
        // the labels are in the language of the system
        return new ToolAnswer(0, "        TYPE               : 10  WIN32_OWN_PROCESS\r\n        시작 유형          : " + services.get(service)
                + "\r\n        ERROR_CONTROL      : 1   NORMAL\r\n", "", false);
    }

    // TODO-CASE held services are disabled and released to the start type each had, and one that is not installed is left out
    @Test
    void theStartTypeOfEachServiceComesBack() throws Exception {
        services.put("a", "2   AUTO_START  (DELAYED)");
        services.put("b", "3   DEMAND_START");
        ServiceStartHold hold = new ServiceStartHold();

        for (String service : List.of("a", "b", "absent")) {
            hold.hold(this::sc, service, lib);
        }
        assertThat(services).containsOnly(Map.entry("a", "4   DISABLED"), Map.entry("b", "4   DISABLED"));
        // held again, as a run does before it takes new services back
        hold.hold(this::sc, "a", lib);
        hold.release(this::sc);

        assertThat(services).containsOnly(Map.entry("a", "2   AUTO_START  (DELAYED)"), Map.entry("b", "3   DEMAND_START"));
    }

    // TODO-CASE the record of held services is one line of service and start type each, in the order they were held
    @Test
    void theRecordIsTheseBytes() throws Exception {
        services.put("a", "2   AUTO_START  (DELAYED)");
        services.put("b", "3   DEMAND_START");
        services.put("c", "2   AUTO_START");
        ServiceStartHold hold = new ServiceStartHold();

        for (String service : List.of("a", "b", "c")) {
            hold.hold(this::sc, service, lib);
        }

        assertThat(lib.resolve(".service-start")).binaryContent().isEqualTo("a=delayed-auto\nb=demand\nc=auto\n".getBytes(StandardCharsets.UTF_8));
    }

    // TODO-CASE a service that the operator had disabled stays disabled and is said to be kept off, also after the release
    @Test
    void aServiceThatTheOperatorDisabledStaysDisabled() throws Exception {
        services.put("a", "4   DISABLED");
        ServiceStartHold hold = new ServiceStartHold();

        hold.hold(this::sc, "a", lib);
        hold.release(this::sc);

        assertThat(services).containsOnly(Map.entry("a", "4   DISABLED"));
        assertThat(hold.keptOff("a")).isTrue();
    }

    // TODO-CASE a service that cannot be released is named and the others are released all the same
    @Test
    void oneRefusalDoesNotKeepTheOthersHeld() throws Exception {
        services.put("a", "2   AUTO_START");
        services.put("b", "2   AUTO_START");
        ServiceStartHold hold = new ServiceStartHold();
        hold.hold(this::sc, "a", lib);
        hold.hold(this::sc, "b", lib);
        refused.add("a");

        assertThatThrownBy(() -> hold.release(this::sc)).isInstanceOf(IOException.class).hasMessageContaining("config a ");

        assertThat(services).containsEntry("b", "2   AUTO_START");
    }

    // TODO-CASE the start type of a service that a run left disabled comes back from the record of that run
    @Test
    void theRecordOfAnEndedRunBringsTheStartTypeBack() throws Exception {
        services.put("a", "2   AUTO_START  (DELAYED)");
        services.put("b", "3   DEMAND_START");
        ServiceStartHold ended = new ServiceStartHold();
        ended.hold(this::sc, "a", lib);
        ended.hold(this::sc, "b", lib);

        ServiceStartHold next = new ServiceStartHold();
        next.hold(this::sc, "a", lib);
        next.hold(this::sc, "b", lib);
        next.release(this::sc);

        assertThat(services).containsOnly(Map.entry("a", "2   AUTO_START  (DELAYED)"), Map.entry("b", "3   DEMAND_START"));
        assertThat(lib).isEmptyDirectory();
    }

    // TODO-CASE a run that registered the services anew leaves no record, so a service disabled later stays disabled
    @Test
    void anEndedHoldLeavesNoRecord() throws Exception {
        services.put("a", "2   AUTO_START");
        ServiceStartHold installation = new ServiceStartHold();
        installation.hold(this::sc, "a", lib);
        // the registration gives the service its start type
        services.put("a", "2   AUTO_START");
        installation.end(lib);
        assertThat(lib).isEmptyDirectory();
        services.put("a", "4   DISABLED");

        ServiceStartHold next = new ServiceStartHold();
        next.hold(this::sc, "a", lib);
        next.release(this::sc);

        assertThat(next.keptOff("a")).isTrue();
        assertThat(services).containsOnly(Map.entry("a", "4   DISABLED"));
    }

    // TODO-CASE the record of an ended run goes with the new registration also when no service is installed to be held
    @Test
    void aLeftRecordGoesWhenNoServiceWasInstalled() throws Exception {
        Files.writeString(lib.resolve(ServiceStartHold.RECORD), "a=auto\n");
        ServiceStartHold installation = new ServiceStartHold();
        installation.hold(this::sc, "a", lib);

        installation.end(lib);

        assertThat(lib).isEmptyDirectory();
    }
}
