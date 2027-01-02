// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.regex.Pattern;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** How the checks of the build read the two files that they compare the resolved artifacts with. */
@VeridgerKind("UNIT")
class VerificationChecksTest {

    private static String metadata(String rule) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
                   <configuration><trusted-artifacts>%s</trusted-artifacts></configuration>
                </verification-metadata>
                """.formatted(rule);
    }

    // TODO-CASE a rule by file name counts in every form that XML allows, a name without regex is taken as it is, and a rule in a comment is none
    @Test
    @DisplayName("a rule by file name counts in every form that XML allows, a name without regex is taken as it is, and a rule in a comment is none")
    void theRulesByFileNameAreRead() {
        assertThat(VerifyTrustedArtifactsTask.trustPatterns(metadata("""
                <trust file=".*-sources[.]jar" regex="true" reason="read by the IDE alone"/>
                <trust regex = 'true'
                       file = '.*-src[.]zip'></trust>
                <trust file="b.*" regex="TRUE"/>
                <trust file="c.*" regex="True"/>
                <trust file="d.*" regex="false"/>
                <trust file="a.jar"/>
                <!-- <trust group="org.example"/> -->
                """))).containsExactly(".*-sources[.]jar", ".*-src[.]zip", "b.*", "c.*", Pattern.quote("d.*"),
                Pattern.quote("a.jar"));
    }

    // TODO-CASE a rule by group, name or version, or one that names no file, is refused in whatever quotes it is written
    @ParameterizedTest
    @ValueSource(strings = {"<trust group=\"org.example\"/>", "<trust group='org.example'/>", "<trust group = 'org.example' file='a.jar'/>",
        "<trust file='a.jar' version='1'/>", "<trust/>"})
    @DisplayName("a rule by group, name or version, or one that names no file, is refused in whatever quotes it is written")
    void aRuleThatTrustsMoreThanAFileNameIsRefused(String rule) {
        String metadata = metadata(rule);

        assertThatThrownBy(() -> VerifyTrustedArtifactsTask.trustPatterns(metadata)).isInstanceOf(GradleException.class)
                .hasMessageContaining("only <trust file=");
    }

    // TODO-CASE the notices name a group only where it stands by itself, and not as the start or the end of the name of another group
    @Test
    @DisplayName("the notices name a group only where it stands by itself, and not as the start or the end of the name of another group")
    void aGroupIsNamedByItself() {
        assertThat(CheckThirdPartyNoticesTask.names("the libraries of `org.example`.", "org.example")).isTrue();
        assertThat(CheckThirdPartyNoticesTask.names("org.example:library", "org.example")).isTrue();
        for (String other : new String[] {"org.example.web", "org.example-web", "org.examples", "com.org.example"}) {
            assertThat(CheckThirdPartyNoticesTask.names("the libraries of " + other + ".", "org.example")).as(other).isFalse();
        }
    }
}
