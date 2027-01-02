// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ScriptedSecretInput;

/** The account and typed password of one run. */
@VeridgerKind("UNIT")
class PromptedCredentialsPropertySourceTest {

    record Connection(String url, String username, String password) {
    }

    private static PromptedCredentialsPropertySource source(ScriptedSecretInput input) {
        return new PromptedCredentialsPropertySource("ownerAccount", "app.jdbc.username", "app.jdbc.password", "owner", "prompt text", input,
                () -> new IllegalStateException("empty"));
    }

    // TODO-CASE the username needs no input, the password is read once however often it is asked for, and the typed characters are wiped
    @Test
    void thePasswordIsAskedForOnce() {
        char[] typed = "typed-ddl-password".toCharArray();
        ScriptedSecretInput input = new ScriptedSecretInput(typed);
        PromptedCredentialsPropertySource source = source(input);

        assertThat(source.getName()).isEqualTo("ownerAccount");
        assertThat(source.getProperty("app.jdbc.username")).isEqualTo("owner");
        assertThat(source.getProperty("app.schema.name")).as("no other key is answered").isNull();
        assertThat(input.reads()).as("nothing is asked until the password is").isZero();

        assertThat(source.getProperty("app.jdbc.password")).isEqualTo("typed-ddl-password");
        assertThat(source.getProperty("app.jdbc.password")).isEqualTo("typed-ddl-password");
        assertThat(input.reads()).isEqualTo(1);
        assertThat(input.lastPrompt()).isEqualTo("prompt text");
        assertThat(typed).containsOnly('\0');
        assertThat(source.toString()).doesNotContain("typed-ddl-password");
    }

    // TODO-CASE an empty or missing input is refused with what the caller gives, and the refusal repeats at the next question
    @Test
    void anEmptyInputIsRefused() {
        for (char[] answer : new char[][] {new char[0], null}) {
            ScriptedSecretInput input = new ScriptedSecretInput(answer);
            PromptedCredentialsPropertySource source = source(input);

            assertThatThrownBy(() -> source.getProperty("app.jdbc.password")).isInstanceOf(IllegalStateException.class).hasMessage("empty");
            assertThatThrownBy(() -> source.getProperty("app.jdbc.password")).isInstanceOf(IllegalStateException.class);
            assertThat(input.reads()).isEqualTo(2);
        }
    }

    // TODO-CASE the connection settings bind from it: account and password of the source, the URL from the settings, one question
    @Test
    void theConnectionSettingsBind() {
        ScriptedSecretInput input = new ScriptedSecretInput("typed-ddl-password".toCharArray());
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings-file",
                Map.of("app.jdbc.url", "jdbc:postgresql://db.example/ledger", "app.jdbc.username", "service")));
        environment.getPropertySources().addFirst(source(input));

        Connection bound = Binder.get(environment).bind("app.jdbc", Connection.class).get();

        assertThat(bound.username()).as("the typed account wins over the account of the settings file").isEqualTo("owner");
        assertThat(bound.password()).isEqualTo("typed-ddl-password");
        assertThat(bound.url()).isEqualTo("jdbc:postgresql://db.example/ledger");
        assertThat(input.reads()).isEqualTo(1);
    }
}
