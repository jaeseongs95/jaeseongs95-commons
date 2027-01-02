// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.stream.Stream;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * The JDBC driver of a database, which the user provides: no vendor driver is shipped. The jars are never read where the user keeps them: each is copied to a private file
 * ({@link JarCopier}), the digest of the copy is compared with the one asked for, and a class loader of its own (its parent is the platform class loader, so no driver of the
 * application's class path can stand in) reads the copy. A swap of the user's file after the check therefore does not change what runs. {@link java.sql.DriverManager}, the
 * JVM's global list of drivers, is not asked.
 *
 * <p>Make it a bean of the application: a class loader lives as long as the application and is closed with it, so a driver is read once however many connections and pools use it.
 *
 * <p>A JDBC 4 driver still puts itself on that global list when its class is loaded (pgjdbc's does), and the list holds the driver's class, and so its class loader, for as long
 * as the JVM runs. So a close takes those registrations off before it closes the class loader ({@link DriverDeregistration}): a closed driver leaves nothing global behind, and
 * a JVM that opens and closes many (a test run per mutation does) does not keep a copy of the driver for each.
 */
public class JdbcDrivers implements AutoCloseable {
    /** The jars of a folder are read in the order of their names' UTF-16 code units, the same on every OS (a Windows {@code Path} puts {@code a.jar} before {@code B.jar}, a Unix one after it). */
    private static final Comparator<Path> BY_FILE_NAME = Comparator.comparing(file -> String.valueOf(file.getFileName()));

    /** What makes two requests the same driver. */
    private record Key(List<PinnedJar> jars, @Nullable String driverClassName) {
    }

    /** One class loader, the jar copies it reads and the drivers found in it. */
    private static final class Loaded {
        private final List<Path> copies = new ArrayList<>();
        private @Nullable DriverLoader loader;
        private List<Driver> drivers = List.of();
        private int holds;
    }

    /** Guarded, with {@link #closed}, by this object's monitor: no driver is looked for while the loaders are being closed, nor after. */
    private final Map<Key, Loaded> loaded = new LinkedHashMap<>();
    private boolean closed;
    private final String loaderName;
    private final JarCopier copier;

    /**
     * Creates a driver loader registry.
     *
     * @param loaderName the name of the class loaders of the drivers ({@link ClassLoader#getName()}), which stack traces and dumps show
     * @param copier makes the private copies of the jars
     */
    public JdbcDrivers(String loaderName, JarCopier copier) {
        this.loaderName = loaderName;
        this.copier = copier;
    }

    /**
     * The driver of a jar, or of a folder of jars, that accepts {@code url}: the jars as they are now, by the {@code java.sql.Driver} service they announce.
     *
     * @param location the driver jar or directory of jars
     * @param url the JDBC URL to match
     * @return the matching JDBC driver
     * @throws DatabaseException as {@link #load}, and DB_DRIVER_NOT_FOUND when the location holds no jar
     */
    public synchronized Driver find(Path location, String url) {
        requireOpen();
        return load(new DriverRequest(pin(location), null, url)).driver();
    }

    /**
     * The jars at {@code location} with the digests they have now: the jar, or the jar files of the folder in the order of their names.
     *
     * @param location the driver jar or directory of jars
     * @return the pinned jars, at least one
     * @throws DatabaseException DB_DRIVER_NOT_FOUND when there is no jar there or it cannot be read
     */
    public List<PinnedJar> pin(Path location) {
        Path key = location.toAbsolutePath().normalize();
        List<Path> jars = List.of();
        if (Files.isDirectory(key)) {
            try (Stream<Path> files = Files.list(key)) {
                jars = files.filter(Files::isRegularFile).filter(JdbcDrivers::isJar).sorted(BY_FILE_NAME).toList();
            } catch (IOException unreadable) {
                throw notFound("The JDBC driver location " + key + " cannot be read.", unreadable);
            }
        } else if (Files.isRegularFile(key)) {
            jars = List.of(key);
        }
        if (jars.isEmpty()) {
            throw notFound("The JDBC driver location " + key + " is not a jar file or a folder that holds jar files.", null);
        }
        return jars.stream().map(jar -> new PinnedJar(jar, digestOf(jar))).toList();
    }

    /**
     * The SHA-256 of a jar, for its registration.
     *
     * @param jar the jar
     * @return the digest in hexadecimal
     * @throws DatabaseException DB_DRIVER_NOT_FOUND when the file cannot be read
     */
    public String digestOf(Path jar) {
        try (InputStream in = Files.newInputStream(jar)) {
            return HexFormat.of().formatHex(Digests.sha256(in));
        } catch (IOException unreadable) {
            throw notFound("The JDBC driver jar " + jar + " cannot be read.", unreadable);
        }
    }

    /**
     * Loads the driver of a request, or gives the one already loaded from the same jars, digests and class. In order: every path is absolute, normalized and a regular file;
     * it is copied; the copy has the pinned digest; the copy is a jar with entries; the class loader reads the copies; the named class, or the service that takes the URL, is
     * the driver; the driver takes the URL.
     *
     * @param request the jars, the class and the URL
     * @return the loaded driver
     * @throws DatabaseException DB_DRIVER_NOT_FOUND, DB_DRIVER_DIGEST_MISMATCH or DB_DRIVER_REJECTS_URL
     * @throws IllegalStateException after {@link #close}
     */
    public synchronized LoadedJdbcDriver load(DriverRequest request) {
        requireOpen();
        Key key = new Key(request.jars(), request.driverClassName());
        Loaded known = loaded.get(key);
        if (known == null) {
            known = open(request);
            loaded.put(key, known);
        }
        Driver driver = accepting(known.drivers, request.url());
        Loaded held = known;
        held.holds++;
        return new LoadedJdbcDriver(driver, () -> release(key, held));
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The JDBC drivers are closed: a class loader opened now would never be closed.");
        }
    }

    private Loaded open(DriverRequest request) {
        Loaded opened = new Loaded();
        boolean complete = false;
        DatabaseException failure = null;
        try {
            List<URL> urls = new ArrayList<>();
            for (PinnedJar pinned : request.jars()) {
                urls.add(copyChecked(pinned, opened));
            }
            if (urls.isEmpty()) {
                throw notFound("No JDBC driver jar is named.", null);
            }
            DriverLoader loader = new DriverLoader(loaderName, urls.toArray(URL[]::new));
            opened.loader = loader;
            loader.driversRead = true; // set before the first driver class is loaded: a driver whose loading fails half way may have registered already
            opened.drivers = drivers(loader, request);
            complete = true;
            return opened;
        } catch (DatabaseException refused) {
            failure = refused;
            throw refused;
        } finally {
            if (!complete) {
                try {
                    close(opened);
                } catch (DatabaseException closeFailed) {
                    if (failure != null) {
                        failure.addSuppressed(closeFailed);
                    }
                }
            }
        }
    }

    private URL copyChecked(PinnedJar pinned, Loaded opened) {
        Path jar = pinned.jar();
        if (!jar.isAbsolute() || !jar.equals(jar.normalize()) || !Files.isRegularFile(jar)) {
            throw notFound("The JDBC driver jar " + jar + " is not an absolute, normalized path of a regular file.", null);
        }
        try {
            Path copy = copier.copy(jar);
            opened.copies.add(copy);
            String actual = digestOf(copy);
            if (!actual.equalsIgnoreCase(pinned.sha256())) {
                throw new DatabaseException(DatabaseFailure.DB_DRIVER_DIGEST_MISMATCH,
                        "The JDBC driver jar " + jar + " has the SHA-256 " + actual + " and not the registered " + pinned.sha256() + ".");
            }
            try (ZipFile archive = new ZipFile(copy.toFile())) {
                if (archive.size() == 0) {
                    throw notFound("The JDBC driver jar " + jar + " is an empty archive.", null);
                }
            } catch (ZipException notAnArchive) {
                throw notFound("The JDBC driver jar " + jar + " is not a jar.", notAnArchive);
            }
            return copy.toUri().toURL();
        } catch (IOException unreadable) {
            throw notFound("The JDBC driver jar " + jar + " cannot be read.", unreadable);
        }
    }

    private static List<Driver> drivers(DriverLoader loader, DriverRequest request) {
        List<Path> jars = request.jars().stream().map(PinnedJar::jar).toList();
        String className = request.driverClassName();
        List<Driver> found = new ArrayList<>();
        try {
            if (className != null) {
                Class<?> type = Class.forName(className, false, loader);
                if (!Driver.class.isAssignableFrom(type)) {
                    throw notFound("The class " + className + " is not a java.sql.Driver.", null);
                }
                found.add((Driver) type.getConstructor().newInstance());
            } else {
                for (Driver driver : ServiceLoader.load(Driver.class, loader)) {
                    found.add(driver);
                }
            }
        } catch (ReflectiveOperationException | ServiceConfigurationError | LinkageError broken) {
            throw notFound("A JDBC driver at " + jars + " could not be loaded.", broken);
        }
        if (found.isEmpty()) {
            throw notFound("No JDBC driver is at " + jars + ": a jar or a folder of jars that holds a java.sql.Driver service (META-INF/services/java.sql.Driver) is needed.", null);
        }
        return found;
    }

    private static Driver accepting(List<Driver> drivers, String url) {
        List<String> names = new ArrayList<>();
        for (Driver driver : drivers) {
            names.add(driver.getClass().getName());
            try {
                if (driver.acceptsURL(url)) {
                    return driver;
                }
            } catch (SQLException failure) {
                throw new DatabaseException(DatabaseFailure.DB_DRIVER_REJECTS_URL, "The driver " + driver.getClass().getName() + " could not tell whether it accepts the JDBC URL.", failure);
            }
        }
        throw new DatabaseException(DatabaseFailure.DB_DRIVER_REJECTS_URL,
                "None of the JDBC drivers accepts the JDBC URL (drivers found: " + String.join(", ", names) + "). The URL's form is that of another database or driver.");
    }

    private static boolean isJar(Path file) {
        return String.valueOf(file.getFileName()).toLowerCase(java.util.Locale.ROOT).endsWith(".jar");
    }

    private static DatabaseException notFound(String message, @Nullable Throwable cause) {
        return cause == null ? new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, message) : new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, message, cause);
    }

    private synchronized void release(Key key, Loaded held) {
        held.holds--;
        if (held.holds == 0 && loaded.remove(key, held)) {
            close(held);
        }
    }

    /** Drivers off the global list, the class loader closed, the copies removed; each step is tried whatever the one before it did. */
    private void close(Loaded held) {
        DatabaseException failed = null;
        DriverLoader loader = held.loader;
        if (loader != null) {
            try {
                if (loader.driversRead) {
                    loader.deregisterDrivers();
                }
            } catch (IOException | ReflectiveOperationException | LinkageError | RuntimeException failure) {
                failed = with(failed, notFound("The JDBC drivers could not be taken off the DriverManager.", failure));
            }
            try {
                loader.close();
            } catch (IOException failure) {
                failed = with(failed, notFound("The class loader of a JDBC driver could not be closed.", failure));
            }
        }
        for (Path copy : held.copies) {
            try {
                copier.discard(copy);
            } catch (IOException failure) {
                failed = with(failed, notFound("The copy " + copy + " of a JDBC driver jar could not be removed.", failure));
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    private static DatabaseException with(@Nullable DatabaseException first, DatabaseException next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    /**
     * The class loader of one driver location. It can define a copy of {@link DriverDeregistration} in itself: only a class of this loader is let take off the drivers it
     * registered.
     */
    private static final class DriverLoader extends URLClassLoader {
        /** Whether a driver class of this location may have been loaded: a location whose drivers were never looked for registered nothing. */
        private volatile boolean driversRead;

        DriverLoader(String name, URL[] urls) {
            super(name, urls, ClassLoader.getPlatformClassLoader());
        }

        void deregisterDrivers() throws IOException, ReflectiveOperationException {
            byte[] code;
            try (InputStream compiled = JdbcDrivers.class.getResourceAsStream(DriverDeregistration.class.getSimpleName() + ".class")) {
                if (compiled == null) {
                    throw new IOException("The class " + DriverDeregistration.class.getName() + " is not among the application's resources.");
                }
                code = compiled.readAllBytes();
            }
            Class<?> copy = defineClass(DriverDeregistration.class.getName(), code, 0, code.length);
            ((Runnable) copy.getDeclaredConstructor().newInstance()).run();
        }
    }

    /** Closes every loaded driver: the application's context does it (Spring ends an {@code AutoCloseable} bean by {@code close()}), a command that made its own does it by try-with-resources. */
    @Override
    public synchronized void close() {
        closed = true;
        DatabaseException failed = null;
        for (Loaded held : loaded.values()) {
            try {
                close(held);
            } catch (DatabaseException failure) {
                failed = with(failed, failure);
            }
        }
        loaded.clear();
        if (failed != null) {
            throw failed;
        }
    }
}
