// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalNotFoundException;
import java.util.Optional;

/**
 * The account this process runs as: the JDK's {@link ProcessHandle} names it (with its domain on Windows, {@code DOMAIN\name}), and the lookup service of the file system turns
 * the name into a principal that compares equal to the owner of a file. The system property {@code user.name} is not used: it has no domain, so on a computer that has a domain
 * account and a local account of one name it can name the other account.
 */
public final class ProcessAccount {

    private ProcessAccount() {
    }

    /**
     * The name of the account of this process.
     *
     * @return the name, or empty when it cannot be told
     */
    public static Optional<String> name() {
        return nameOf(ProcessHandle.current());
    }

    /**
     * The name of the account that {@code process} runs as (Windows does not tell it of the process of another account). An account that has a number and no name, as a
     * container may be given, goes by its number, which is also what the file system calls the owner of its files.
     *
     * @param process the process
     * @return the name, or empty when it cannot be told
     * @throws NullPointerException when {@code process} is null
     */
    public static Optional<String> nameOf(ProcessHandle process) {
        Optional<String> named = process.info().user();
        return named.isPresent() ? named : ProcStat.ownerOf(process.pid());
    }

    /**
     * The account of this process as a principal of {@code fileSystem}.
     *
     * @param fileSystem the file system that looks the name up
     * @return the principal
     * @throws UserPrincipalNotFoundException when the account is not known to the file system, or it cannot be told (the name in the exception is then {@code <process>})
     * @throws IOException when the lookup fails
     */
    public static UserPrincipal principal(FileSystem fileSystem) throws IOException {
        String name = name().orElseThrow(() -> new UserPrincipalNotFoundException("<process>"));
        return fileSystem.getUserPrincipalLookupService().lookupPrincipalByName(name);
    }
}
