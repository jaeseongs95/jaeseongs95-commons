// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.attribute.UserPrincipal;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * What the host calls the well-known accounts ({@link WellKnownAccount}). The business code asks for a meaning (the service
 * account, the system, the administrators) and gets the name that the lookup service of the file system understands, so a caller writes
 * no name of an account.
 *
 * <p>The one implementation is the Windows API behind {@link #host()}; a test plays a host whose names are not English.
 */
@FunctionalInterface
public interface WellKnownAccounts {

    /**
     * The name of the account on this host, as {@link java.nio.file.attribute.UserPrincipalLookupService#lookupPrincipalByName}
     * takes it and as {@link java.nio.file.attribute.UserPrincipal#getName()} gives it ({@code DOMAIN\name}).
     *
     * @param account the account
     * @return the name
     * @throws IOException when the host cannot tell the name (the status of the failed call is in the message)
     */
    String nameOf(WellKnownAccount account) throws IOException;

    /**
     * The principal of the account on {@code fileSystem}, looked up by the name this host gives it.
     *
     * @param fileSystem where the principal is used
     * @param account    the account
     * @return the principal
     * @throws IOException when the host cannot tell the name or find the principal
     */
    default UserPrincipal principal(FileSystem fileSystem, WellKnownAccount account) throws IOException {
        return fileSystem.getUserPrincipalLookupService().lookupPrincipalByName(nameOf(account));
    }

    /**
     * Whether {@code principal} is the system or the group of the administrators, by the name this host gives them. Both can take
     * any file, so no access list keeps them out.
     *
     * @param principal the principal of an owner or of an entry
     * @return whether it is one of the two
     * @throws IOException when the host cannot tell the names
     */
    default boolean isAdministrative(UserPrincipal principal) throws IOException {
        String name = principal.getName();
        return name.equalsIgnoreCase(nameOf(WellKnownAccount.SYSTEM)) || name.equalsIgnoreCase(nameOf(WellKnownAccount.ADMINISTRATORS));
    }

    /**
     * The accounts of this host, lazily cached per {@link WellKnownAccount} for the lifetime of the JVM. Nothing is loaded or
     * called until a name is asked for, so a host that never asks (a POSIX file system) never loads the Windows boundary class.
     *
     * @return the accounts of this host
     */
    static WellKnownAccounts host() {
        return WindowsAccountNames::cachedNameOf;
    }

    /**
     * Wraps {@code delegate} in a thread-safe per-account cache that caches successful resolutions only.
     *
     * @param delegate what is asked for a name that is not known yet
     * @return the caching accounts
     */
    static WellKnownAccounts cached(WellKnownAccounts delegate) {
        ConcurrentMap<WellKnownAccount, String> cache = new ConcurrentHashMap<>();
        Object lock = new Object();
        return account -> {
            String known = cache.get(account);
            if (known != null) {
                return known;
            }
            synchronized (lock) {
                known = cache.get(account);
                if (known != null) {
                    return known;
                }
                String resolved = delegate.nameOf(account);
                cache.put(account, resolved);
                return resolved;
            }
        };
    }
}
