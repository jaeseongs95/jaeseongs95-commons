// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig.TlsPolicy;

/** Cases: {@link RemoteConfigProvider} delegates to {@link DatabaseConnectionConfig#create} and derives policy consistently. */
@VeridgerKind("SEC")
class RemoteConfigProviderTest {
    private static final Path PASSWORD_FILE = Path.of("no-such-dir", "unused.credential");
    private static final Path DRIVER = Path.of("no-such-dir", "unused-driver.jar");

    @Test
    @VeridgerCase("CF-TC-SEC-0275")
    void derivesLoopbackPlaintextWhenNoTlsOptionAndNoChosenPolicy() {
        RemoteConfigProvider provider = new RemoteConfigProvider(
                "jdbc:postgresql://127.0.0.1:5432/app", "owner", PASSWORD_FILE, DRIVER, 4, null, Set.of(DatabaseProduct.H2));
        DatabaseConnectionConfig config = provider.provide();
        assertEquals(TlsPolicy.LOOPBACK_PLAINTEXT, config.tlsPolicy());
        assertEquals(4, config.poolSize());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0276")
    void derivesVerifyFullWhenUrlAsksForTlsAndNoChosenPolicy() {
        RemoteConfigProvider provider = new RemoteConfigProvider(
                "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/ca.pem",
                "owner", PASSWORD_FILE, DRIVER, 2, null, Set.of());
        DatabaseConnectionConfig config = provider.provide();
        assertEquals(TlsPolicy.VERIFY_FULL, config.tlsPolicy());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0277")
    void respectsExplicitChosenPolicyAndEnforcesStrictVerification() {
        RemoteConfigProvider provider = new RemoteConfigProvider(
                "jdbc:postgresql://127.0.0.1:5432/app", "owner", PASSWORD_FILE, DRIVER, 2, TlsPolicy.VERIFY_FULL, Set.of());
        DatabaseException refused = assertThrows(DatabaseException.class, provider::provide);
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, refused.code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0278")
    void refusesRefusedProductBeforeParsingMalformedUrl() {
        RemoteConfigProvider provider = new RemoteConfigProvider(
                "jdbc:postgresql://not a valid uri", "owner", PASSWORD_FILE, DRIVER, 2, null, Set.of(DatabaseProduct.POSTGRESQL));
        DatabaseException refused = assertThrows(DatabaseException.class, provider::provide);
        assertEquals(DatabaseFailure.DATABASE_PRODUCT_REFUSED, refused.code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0279")
    void refusesFragmentAndPasswordWhenChosenPolicyIsNull() {
        RemoteConfigProvider fragment = new RemoteConfigProvider(
                "jdbc:postgresql://127.0.0.1:5432/app#frag", "owner", PASSWORD_FILE, DRIVER, 2, null, Set.of());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, fragment::provide).code());

        RemoteConfigProvider password = new RemoteConfigProvider(
                "jdbc:postgresql://127.0.0.1:5432/app?password=secret", "owner", PASSWORD_FILE, DRIVER, 2, null, Set.of());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, password::provide).code());
    }
}
