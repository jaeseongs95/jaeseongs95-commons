// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.springframework.core.env.PropertySource;

import io.github.jaeseongs95.commons.base.SecretInput;

/**
 * An account and its typed password for one run, as two properties to be put in front of every other source
 * (<a href="https://docs.spring.io/spring-boot/reference/features/external-config.html">Spring Boot: external configuration</a>). The password lives in memory only: it is
 * never stored, written or printed.
 *
 * <p>The password is asked for when the property is first asked for (while the settings are bound), not when the source is made, and it is asked for once, whoever asks and
 * however often. What the input throws, and what {@code onEmpty} gives for an empty or missing input, is thrown from that question; after it the next question asks again.
 */
public final class PromptedCredentialsPropertySource extends PropertySource<SecretInput> {

    private final String userKey;
    private final String passwordKey;
    private final String account;
    private final String prompt;
    private final Supplier<? extends RuntimeException> onEmpty;
    private @Nullable String password;

    /**
     * Makes the source. Nothing is read yet.
     *
     * @param name the name of the source in the environment
     * @param userKey the property that is answered with the account
     * @param passwordKey the property that is answered with the password
     * @param account the account
     * @param prompt what a person at a terminal is asked
     * @param input where the password is read from
     * @param onEmpty the refusal of an empty or missing input
     */
    public PromptedCredentialsPropertySource(String name, String userKey, String passwordKey, String account, String prompt, SecretInput input,
            Supplier<? extends RuntimeException> onEmpty) {
        super(name, input);
        this.userKey = Objects.requireNonNull(userKey, "userKey");
        this.passwordKey = Objects.requireNonNull(passwordKey, "passwordKey");
        this.account = Objects.requireNonNull(account, "account");
        this.prompt = Objects.requireNonNull(prompt, "prompt");
        this.onEmpty = Objects.requireNonNull(onEmpty, "onEmpty");
    }

    @Override
    public @Nullable Object getProperty(String name) {
        if (userKey.equals(name)) {
            return account;
        }
        return passwordKey.equals(name) ? password() : null;
    }

    private synchronized String password() {
        if (password == null) {
            char[] typed = getSource().read(prompt);
            try {
                if (typed == null || typed.length == 0) {
                    throw onEmpty.get();
                }
                // a JDBC driver and the property binding take a String, so one copy lives until the run ends
                password = String.valueOf(typed);
            } finally {
                if (typed != null) {
                    Arrays.fill(typed, '\0');
                }
            }
        }
        return password;
    }

    /** The password never appears in a text made from this source. */
    @Override
    public String toString() {
        return "PromptedCredentialsPropertySource[name=" + getName() + ", account=" + account + ", password=<hidden>]";
    }
}
