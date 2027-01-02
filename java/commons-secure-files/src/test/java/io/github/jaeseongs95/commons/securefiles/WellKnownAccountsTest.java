// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.HOST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.attribute.UserPrincipalNotFoundException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;
import java.time.Duration;

/**
 * The well-known accounts of Windows are found by their SID, never by an English name: the Windows API turns the SID into the name of
 * this host, and the judgments follow that name whatever its language (a host in German is played by a table).
 */
@VeridgerKind("UNIT")
class WellKnownAccountsTest {

    /** A Windows in German, as far as the names go: none of them is the English name. */
    private static final WellKnownAccounts GERMAN = account -> switch (account) {
        case SERVICE -> "NT-AUTORITÄT\\LOKALER DIENST";
        case SYSTEM -> "NT-AUTORITÄT\\SYSTEM";
        case ADMINISTRATORS -> "VORDEFINIERT\\Administratoren";
        case EVERYONE -> "Jeder";
        case AUTHENTICATED_USERS -> "NT-AUTORITÄT\\Authentifizierte Benutzer";
        case USERS -> "VORDEFINIERT\\Benutzer";
        default -> throw new IllegalArgumentException("no name in the table: " + account);
    };

    private static final Duration STUCK = Duration.ofSeconds(60);

    private static UserPrincipalLookupService lookupOf(UserPrincipal only) {
        return new UserPrincipalLookupService() {
            @Override
            public UserPrincipal lookupPrincipalByName(String name) throws IOException {
                if (!only.getName().equals(name)) {
                    throw new UserPrincipalNotFoundException(name);
                }
                return only;
            }

            @Override
            public GroupPrincipal lookupPrincipalByGroupName(String group) throws IOException {
                throw new UserPrincipalNotFoundException(group);
            }
        };
    }

    private static void assumeWindows() {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "the Windows API is called on a file system with ACLs only");
    }

    // TODO-CASE the SIDs are the well-known ones: LocalService, NetworkService, SYSTEM, Administrators, Everyone, Authenticated Users, Users
    @Test
    void theSidsAreTheWellKnownOnes() {
        Map<String, String> sids = new HashMap<>();
        for (WellKnownAccount account : WellKnownAccount.values()) {
            sids.put(account.name(), account.sid());
        }

        assertThat(sids).containsExactlyInAnyOrderEntriesOf(Map.of("SERVICE", "S-1-5-19", "NETWORK_SERVICE", "S-1-5-20",
                "SYSTEM", "S-1-5-18", "ADMINISTRATORS", "S-1-5-32-544", "EVERYONE", "S-1-1-0",
                "AUTHENTICATED_USERS", "S-1-5-11", "USERS", "S-1-5-32-545"));
    }

    // TODO-CASE on a host whose names are not English the administrative principals are its own (in any case), not the English ones
    @Test
    void aHostWithOtherNamesIsJudgedBySid() throws IOException {
        assertThat(GERMAN.isAdministrative(new Account("NT-AUTORITÄT\\SYSTEM"))).isTrue();
        assertThat(GERMAN.isAdministrative(new Account("VORDEFINIERT\\Administratoren"))).isTrue();
        assertThat(GERMAN.isAdministrative(new Account("vordefiniert\\administratoren"))).isTrue();
        assertThat(GERMAN.isAdministrative(new Account("nt-autorität\\system"))).isTrue();
        assertThat(GERMAN.isAdministrative(new Account("NT-AUTORITÄT\\LOKALER DIENST"))).isFalse();
        assertThat(GERMAN.isAdministrative(new Account("NT AUTHORITY\\SYSTEM"))).isFalse();
        assertThat(GERMAN.isAdministrative(new Account("BUILTIN\\Administrators"))).isFalse();
    }

    // TODO-CASE the service account is looked up by the name the host gives it, and a name of another language is not found
    @Test
    void theServiceAccountIsLookedUpByTheHostsName() throws IOException {
        Account service = new Account("NT-AUTORITÄT\\LOKALER DIENST");
        InMemoryFileSystem german = new InMemoryFileSystem(InMemoryFileSystem.ACL).withUserLookup(lookupOf(service));

        WellKnownAccounts english = _ -> "NT AUTHORITY\\LocalService";

        assertThat(GERMAN.principal(german, WellKnownAccount.SERVICE)).isSameAs(service);
        assertThatThrownBy(() -> english.principal(german, WellKnownAccount.SERVICE))
                .isInstanceOf(UserPrincipalNotFoundException.class);
    }

    // TODO-CASE the cache asks for each account once, keeps every account apart, and does not keep a failure
    @Test
    void cachedResolvesEachAccountOnceAndDoesNotCacheFailures() throws IOException {
        Map<WellKnownAccount, AtomicInteger> calls = new EnumMap<>(WellKnownAccount.class);
        for (WellKnownAccount account : WellKnownAccount.values()) {
            calls.put(account, new AtomicInteger());
        }
        AtomicInteger failOnce = new AtomicInteger();
        WellKnownAccounts cached = WellKnownAccounts.cached(account -> {
            int attempt = calls.get(account).incrementAndGet();
            if (account == WellKnownAccount.SYSTEM && failOnce.getAndIncrement() == 0) {
                throw new IOException("transient lookup failure");
            }
            return account.name() + "-" + attempt;
        });

        assertThatThrownBy(() -> cached.nameOf(WellKnownAccount.SYSTEM)).isInstanceOf(IOException.class);
        for (int i = 0; i < 2; i++) {
            assertThat(cached.nameOf(WellKnownAccount.SYSTEM)).isEqualTo("SYSTEM-2");
            assertThat(cached.nameOf(WellKnownAccount.ADMINISTRATORS)).isEqualTo("ADMINISTRATORS-1");
            assertThat(cached.nameOf(WellKnownAccount.SERVICE)).isEqualTo("SERVICE-1");
        }
        assertThat(calls.get(WellKnownAccount.SYSTEM)).hasValue(2);
        assertThat(calls.get(WellKnownAccount.ADMINISTRATORS)).hasValue(1);
    }

    // TODO-CASE a caller that waits while another resolves the same account gets the name the other resolved, and the host is asked once
    @Test
    void aWaitingCallerTakesTheResolvedName() throws Exception {
        CountDownLatch resolving = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        WellKnownAccounts cached = WellKnownAccounts.cached(_ -> {
            calls.incrementAndGet();
            resolving.countDown();
            try {
                release.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
            return "resolved";
        });
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> first = pool.submit(() -> cached.nameOf(WellKnownAccount.SERVICE));
            assertThat(resolving.await(STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            CompletableFuture<Thread> waiterThread = new CompletableFuture<>();
            Future<String> second = pool.submit(() -> {
                waiterThread.complete(Thread.currentThread());
                return cached.nameOf(WellKnownAccount.SERVICE);
            });
            Thread waiter = waiterThread.get(STUCK.toSeconds(), TimeUnit.SECONDS);
            Awaiting.until(() -> waiter.getState() == Thread.State.BLOCKED, STUCK, "the second caller waits for the lock");
            release.countDown();

            assertThat(first.get(STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo("resolved");
            assertThat(second.get(STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo("resolved");
        }
        assertThat(calls).hasValue(1);
    }

    // TODO-CASE on Windows each well-known account has a name on this host, the file system finds it, and they are distinct accounts
    @Test
    void eachSidIsAnAccountOfThisHost() throws IOException {
        assumeWindows();
        UserPrincipalLookupService lookup = HOST.getUserPrincipalLookupService();
        Map<WellKnownAccount, UserPrincipal> found = new EnumMap<>(WellKnownAccount.class);

        for (WellKnownAccount account : WellKnownAccount.values()) {
            String name = WellKnownAccounts.host().nameOf(account);
            found.put(account, lookup.lookupPrincipalByName(name));
            String principalName = found.get(account).getName();
            assertThat(principalName.startsWith("\\") ? principalName.substring(1) : principalName).as("%s", account)
                    .isEqualToIgnoringCase(name);
            assertThat(new WindowsAccountNames().nameOf(account)).isEqualTo(name);
        }
        assertThat(found.values()).doesNotHaveDuplicates();
        assertThat(WellKnownAccounts.host().nameOf(WellKnownAccount.EVERYONE)).as("an account without a domain").doesNotContain("\\");
        assertThat(WellKnownAccounts.host().nameOf(WellKnownAccount.SYSTEM)).as("an account with a domain").contains("\\");
    }

    // TODO-CASE on Windows the service principal is the one of the name of its SID, and SYSTEM and Administrators are administrative by SID, LocalService and Everyone are not
    @Test
    void theHostIsJudgedByTheSid() throws IOException {
        assumeWindows();
        UserPrincipalLookupService lookup = HOST.getUserPrincipalLookupService();
        WellKnownAccounts host = WellKnownAccounts.host();

        assertThat(host.principal(HOST, WellKnownAccount.SERVICE)).isEqualTo(lookup.lookupPrincipalByName(host.nameOf(WellKnownAccount.SERVICE)));
        assertThat(host.isAdministrative(lookup.lookupPrincipalByName(host.nameOf(WellKnownAccount.SYSTEM)))).isTrue();
        assertThat(host.isAdministrative(lookup.lookupPrincipalByName(host.nameOf(WellKnownAccount.ADMINISTRATORS)))).isTrue();
        assertThat(host.isAdministrative(host.principal(HOST, WellKnownAccount.SERVICE))).isFalse();
        assertThat(host.isAdministrative(host.principal(HOST, WellKnownAccount.EVERYONE))).isFalse();
    }

    // TODO-CASE a SID that no account has, and a text that is no SID, are an IOException naming the function and the status
    @Test
    void anUnknownSidIsRefused() {
        assumeWindows();

        assertThatThrownBy(() -> new WindowsAccountNames().nameOfSid("S-1-5-21-1-2-3-424242")).isInstanceOf(IOException.class)
                .hasMessageContaining("LookupAccountSidW").hasMessageContaining("status");
        assertThatThrownBy(() -> new WindowsAccountNames().nameOfSid("not a sid")).isInstanceOf(IOException.class)
                .hasMessageContaining("ConvertStringSidToSidW");
    }
}
