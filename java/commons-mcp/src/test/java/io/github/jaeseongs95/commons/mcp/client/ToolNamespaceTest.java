// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ToolNamespaceTest {

    private static final List<String> REQUIRED = List.of("artifact_status", "artifact_chunk");

    // TODO-CASE the direct names and one prefixed namespace resolve without mixing them
    @Test
    void resolvesDirectAndOnePrefixedNamespaceWithoutMixingThem() {
        Resolution.Found direct = (Resolution.Found) ToolNamespace.resolve(REQUIRED, REQUIRED);
        assertThat(direct.prefix()).isEmpty();
        assertThat(direct.tool("artifact_chunk")).isEqualTo("artifact_chunk");

        List<String> portal = REQUIRED.stream().map(name -> "pre_" + name).toList();
        Resolution.Found namespaced = (Resolution.Found) ToolNamespace.resolve(portal, REQUIRED);
        assertThat(namespaced.prefix()).isEqualTo("pre_");
        assertThat(namespaced.tool("artifact_chunk")).isEqualTo("pre_artifact_chunk");
    }

    // TODO-CASE complete direct names win, and two complete prefixed namespaces are ambiguous
    @Test
    void prefersACompleteDirectContractButRefusesTwoCompletePrefixedNamespaces() {
        List<String> directAndPrefixed = List.of("artifact_status", "artifact_chunk", "pre_artifact_status", "pre_artifact_chunk");
        assertThat(ToolNamespace.resolve(directAndPrefixed, REQUIRED))
                .isInstanceOfSatisfying(Resolution.Found.class, found -> assertThat(found.prefix()).isEmpty());

        List<String> ambiguous = List.of("pre_artifact_status", "pre_artifact_chunk", "other_artifact_status", "other_artifact_chunk");
        assertThat(ToolNamespace.resolve(ambiguous, REQUIRED)).isEqualTo(new Resolution.Ambiguous(List.of("other_", "pre_")));
    }

    // TODO-CASE the missing names are those of the closest namespace
    @Test
    void reportsMissingNamesFromTheClosestNamespace() {
        assertThat(ToolNamespace.resolve(List.of("pre_artifact_status"), REQUIRED))
                .isEqualTo(new Resolution.Missing(List.of("artifact_chunk")));
    }
}
