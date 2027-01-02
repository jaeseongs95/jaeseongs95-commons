// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What is taken for a secret in a text. */
@VeridgerKind("UNIT")
class SecretLiteralsTest {

    // TODO-CASE the scan sees a token, a hexadecimal string, a DSN with a password and a password setting
    @Test
    void aPlantedSecretIsSeen() {
        for (String planted : List.of("token: " + "Ab3".repeat(15), "key=" + "0123456789abcdef".repeat(2), "url: jdbc:postgresql://db/ledger?user=a&password=x1",
                "jdbc:postgresql://user:secret@db/ledger", "password: hunter2")) {
            assertThat(SecretLiterals.looksLikeSecret(planted)).as(planted).isTrue();
        }
    }

    // TODO-CASE 32 characters are a secret and 31 are not, a base64 string needs a digit and both cases, and its padding is at most two characters
    @Test
    void theBordersOfTheScan() {
        String hex = "0123456789abcdef".repeat(2);
        String base64 = "Gh7".repeat(10) + "Gh";
        for (String secret : List.of(hex, hex + "g", "key: " + hex + "\n", base64, base64 + "=", base64 + "==", "x " + base64 + "\n", "Gh7-".repeat(8),
                "Gh7+".repeat(8), "Gh7/".repeat(8), "Gh7_".repeat(8))) {
            assertThat(SecretLiterals.looksLikeSecret(secret)).as(secret).isTrue();
        }
        for (String other : List.of(hex.substring(1), base64.substring(1), "Ghk".repeat(10) + "Gh", "gh7".repeat(10) + "gh", "GH7".repeat(10) + "GH",
                base64 + "===", base64 + "=a", "Gh7 ".repeat(8), "", "=".repeat(40))) {
            assertThat(SecretLiterals.looksLikeSecret(other)).as(other).isFalse();
        }
    }
}
