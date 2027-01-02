// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * A resident program's hold on its state folder. The program holds the lock of its instance for its whole life, so a second program on the same folder ends at once; the operating
 * system releases the lock however the process ends. The address is published and withdrawn only while the lock is held, which is why a program may withdraw its address by reading
 * it and then removing it: no other program publishes in between. It withdraws only an address that names its own process.
 *
 * <p>A client sends the secret only while the address names the port, so the address is withdrawn before the program stops listening: the port of a program that has ended is free
 * for every account.
 *
 * @param <A> the address
 */
public final class ResidentPublication<A extends ProgramAddress> implements Closeable {

    /**
     * Writes the address where its {@link AddressBook} reads it, whole and private to the account.
     *
     * @param <A> the address
     */
    @FunctionalInterface
    public interface Writer<A extends ProgramAddress> {
        /**
         * Writes the address.
         *
         * @param address what is published
         * @throws IOException when it cannot be written
         */
        void write(A address) throws IOException;
    }

    private final FileChannel channel;
    private final FileLock lock;
    private final AddressBook<A> book;
    private final Writer<A> writer;
    private boolean published;
    private boolean withdrawn;

    private ResidentPublication(FileChannel channel, FileLock lock, AddressBook<A> book, Writer<A> writer) {
        this.channel = channel;
        this.lock = lock;
        this.book = book;
        this.writer = writer;
    }

    /**
     * Takes the lock of the instance, making its folder and file when they are missing.
     *
     * @param <A> the address
     * @param instanceLock the lock file of the state folder
     * @param protection who may use what is made
     * @param book where the address is read and removed
     * @param writer how the address is written
     * @return the hold, or empty when another program holds the folder
     * @throws IOException when the folder or the lock file cannot be made or used
     */
    public static <A extends ProgramAddress> Optional<ResidentPublication<A>> claim(Path instanceLock, PathProtection protection, AddressBook<A> book, Writer<A> writer)
            throws IOException {
        Objects.requireNonNull(book, "book");
        Objects.requireNonNull(writer, "writer");
        Path folder = instanceLock.toAbsolutePath().getParent();
        if (folder != null) {
            OwnerFolders.create(folder, protection);
        }
        FileChannel channel = OwnerFolders.openLockFile(instanceLock, protection);
        @Nullable FileLock lock = null;
        try {
            lock = FileLocks.tryLock(channel);
        } finally {
            if (lock == null) {
                channel.close();
            }
        }
        return lock == null ? Optional.empty() : Optional.of(new ResidentPublication<>(channel, lock, book, writer));
    }

    /**
     * Publishes the address, unless the publication has been withdrawn (the program is ending).
     *
     * @param address where the program is
     * @return whether it was published
     * @throws IOException when it cannot be written
     */
    public synchronized boolean publish(A address) throws IOException {
        if (withdrawn) {
            return false;
        }
        published = true;
        writer.write(address);
        return true;
    }

    /**
     * Removes the address if it names this process, and publishes nothing from now on. Safe to call more than once and from any thread.
     *
     * @throws IOException when the address cannot be read or removed
     */
    public synchronized void withdraw() throws IOException {
        withdrawn = true;
        if (published) {
            Optional<A> there = book.read();
            if (there.isPresent() && there.orElseThrow().pid() == ProcessHandle.current().pid()) {
                book.remove();
            }
            published = false;
        }
    }

    /** Withdraws the address and releases the lock of the instance. */
    @Override
    public void close() throws IOException {
        try (channel; lock) {
            withdraw();
        }
    }
}
