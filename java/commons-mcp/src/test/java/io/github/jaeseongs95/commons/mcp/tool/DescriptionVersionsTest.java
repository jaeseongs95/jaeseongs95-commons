// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import io.github.jaeseongs95.commons.base.Deprecation;
import io.github.jaeseongs95.commons.base.Deprecations;
import io.github.jaeseongs95.commons.base.StableVersion;
import io.github.jaeseongs95.commons.mcp.schema.SchemaDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class DescriptionVersionsTest {

    private enum Kind {
        TOOL, PARAMETER
    }

    private static final Deprecations<Kind> LIST = new Deprecations<>(List.of(
            new Deprecation<>(Kind.TOOL, "old_tool", StableVersion.parse("15.1.0"), "new_tool"),
            new Deprecation<>(Kind.PARAMETER, "issue_save.oldKey", StableVersion.parse("15.2.0"), "newKey"),
            new Deprecation<>(Kind.PARAMETER, "other.oldKey", StableVersion.parse("15.2.0"), "newKey")));

    private static DescriptionVersions<Kind> versions(String serverVersion) {
        return new DescriptionVersions<>("Product", serverVersion, LIST, Kind.TOOL, Kind.PARAMETER,
                entry -> "DEPRECATED since " + entry.since() + ", removed in " + entry.removedIn() + ".0.0: use " + entry.replacement() + " instead.");
    }

    private static SchemaDocument input() {
        return SchemaDocument.copyOf(Map.of("type", "object", "properties", Map.of(
                "oldKey", Map.of("type", "string", "description", "The old key."),
                "kept", Map.of("type", "string", "description", "Kept."))));
    }

    // TODO-CASE the marker refuses a server without a version instead of stamping without one
    @Test
    @DisplayName("the marker refuses server settings without a version instead of stamping without one")
    void refusesSettingsWithoutAVersion() {
        assertThatThrownBy(() -> versions(null)).isInstanceOf(NullPointerException.class).hasMessage("serverVersion");
    }

    // TODO-CASE the marker is the product and the version of the server in brackets in front of the description
    @Test
    @DisplayName("the marker is the product and the version of the server in brackets in front of the description")
    void theMarkerStandsInFrontOfTheDescription() {
        DescriptionVersions<Kind> versions = versions("11.1.0");

        assertThat(versions.serverVersion()).isEqualTo("11.1.0");
        assertThat(versions.marker()).isEqualTo("[Product 11.1.0] ");
        assertThat(versions.stamp("get", "Read it.")).isEqualTo("[Product 11.1.0] Read it.");
    }

    // TODO-CASE a deprecated tool is described with the marker, then the notice, then its description; another tool is not
    @Test
    void aDeprecatedToolIsMarked() {
        DescriptionVersions<Kind> versions = versions("15.3.0");

        assertThat(versions.stamp("old_tool", "Saves."))
                .isEqualTo("[Product 15.3.0] DEPRECATED since 15.1.0, removed in 16.0.0: use new_tool instead. Saves.");
        assertThat(versions.stamp("issue_save", "Saves.")).isEqualTo("[Product 15.3.0] Saves.");
    }

    // TODO-CASE a deprecated argument of the tool gets the notice; other arguments and the same argument of another tool do not
    @Test
    void aDeprecatedArgumentIsMarked() {
        DescriptionVersions<Kind> versions = versions("15.3.0");
        SchemaDocument issue = input();
        versions.markParameters("issue_save", issue);
        assertThat(issue.description("oldKey")).contains("DEPRECATED since 15.2.0, removed in 16.0.0: use newKey instead. The old key.");
        assertThat(issue.description("kept")).contains("Kept.");

        SchemaDocument spec = input();
        versions.markParameters("spec_save", spec);
        assertThat(spec.description("oldKey")).contains("The old key.");
    }
}
