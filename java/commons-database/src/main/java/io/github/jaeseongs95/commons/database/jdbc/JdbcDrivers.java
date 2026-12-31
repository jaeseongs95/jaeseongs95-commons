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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.stream.Stream;


import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * The JDBC driver of a database, which the user provides: no vendor driver is shipped. The user names a jar, or a folder of jars; the jars are read by a class
 * loader of their own (its parent is the platform class loader, so no driver of the application's own class path can stand in for them), and the driver is found the way JDBC says
 * a driver announces itself: the {@code java.sql.Driver} service of the jar ({@link ServiceLoader}, {@code META-INF/services/java.sql.Driver}). Of the drivers found, the one
 * whose {@link Driver#acceptsURL} takes the URL is the driver of the connection. {@link java.sql.DriverManager}, the JVM's global list of drivers, is not asked.
 *
 * <p>Make it a bean of the application: the class loader of a location lives as long as the application and is closed with it, so a driver is read from its jar once however many connections and pools use it.
 *
 * <p>A JDBC 4 driver still puts itself on that global list when its class is loaded (pgjdbc's does), and the list holds the driver's class, and so its class loader, for as long
 * as the JVM runs. So a close takes those registrations off before it closes the class loader ({@link DriverDeregistration}): a closed location leaves nothing global behind, and
 * a JVM that opens and closes many (a test run per mutation does) does not keep a copy of the driver for each.
 */
public class JdbcDrivers implements AutoCloseable {
    /** The jars of a folder are read in the order of their names' UTF-16 code units, the same on every OS (a Windows {@code Path} puts {@code a.jar} before {@code B.jar}, a Unix one after it). */
    private static final Comparator<Path> BY_FILE_NAME = Comparator.comparing(file -> file.getFileName().toString());

    /** Guarded, with {@link #closed}, by this object's monitor: no driver is looked for while the loaders are being closed, nor after. */
    private final Map<Path, DriverLoader> loaders = new HashMap<>();
    private boolean closed;
    private final String loaderName;

    /**
     * Creates a driver loader registry.
     *
     * @param loaderName the name of the class loaders of the driver locations ({@link ClassLoader#getName()}), which stack traces and dumps show
     */
    public JdbcDrivers(String loaderName) {
        this.loaderName = loaderName;
    }

    /**
     * The driver at {@code location} that accepts {@code url}.
     *
     * @param location the driver jar or directory of jars
     * @param url the JDBC URL to match
     * @return the matching JDBC driver
     * @throws DatabaseException DB_DRIVER_NOT_FOUND when the location holds no driver, DB_DRIVER_REJECTS_URL when the drivers it holds do not take this URL
     */
    public synchronized Driver find(Path location, String url) {
        List<Driver> drivers = drivers(location);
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
                "None of the JDBC drivers at " + location + " accepts the JDBC URL (drivers found: " + String.join(", ", names) + "). The URL's form is that of another database or driver.");
    }

    private List<Driver> drivers(Path location) {
        if (closed) {
            throw new IllegalStateException("The JDBC drivers are closed: a class loader opened now would never be closed.");
        }
        Path key = location.toAbsolutePath().normalize();
        DriverLoader existing = loaders.get(key);
        boolean newlyOpened = existing == null;
        DriverLoader loader = newlyOpened ? open(loaderName, key) : existing;
        if (newlyOpened) {
            loaders.put(key, loader);
        }
        loader.driversRead = true; // set before the first driver class is loaded: a driver whose loading fails half way may have registered already
        List<Driver> found = new ArrayList<>();
        try {
            for (Driver driver : ServiceLoader.load(Driver.class, loader)) {
                found.add(driver);
            }
        } catch (ServiceConfigurationError broken) {
            DatabaseException failure = new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, "A JDBC driver at " + location + " could not be loaded.", broken);
            if (newlyOpened) {
                discard(key, loader, failure);
            }
            throw failure;
        }
        if (found.isEmpty()) {
            DatabaseException failure = new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND,
                    "No JDBC driver is at " + location + ": a jar or a folder of jars that holds a java.sql.Driver service (META-INF/services/java.sql.Driver) is needed.");
            if (newlyOpened) {
                discard(key, loader, failure);
            }
            throw failure;
        }
        return found;
    }

    private void discard(Path key, DriverLoader loader, DatabaseException failure) {
        loaders.remove(key, loader);
        try {
            close(loader, key);
        } catch (DatabaseException closeFailed) {
            failure.addSuppressed(closeFailed);
        }
    }

    private static DriverLoader open(String loaderName, Path location) {
        List<URL> urls = new ArrayList<>();
        try {
            if (Files.isDirectory(location)) {
                try (Stream<Path> files = Files.list(location)) {
                    for (Path file : files.filter(Files::isRegularFile).filter(JdbcDrivers::isJar).sorted(BY_FILE_NAME).toList()) {
                        urls.add(file.toUri().toURL());
                    }
                }
            } else if (Files.isRegularFile(location)) {
                urls.add(location.toUri().toURL());
            }
        } catch (IOException unreadable) {
            throw new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, "The JDBC driver location " + location + " cannot be read.", unreadable);
        }
        if (urls.isEmpty()) {
            throw new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, "The JDBC driver location " + location + " is not a jar file or a folder that holds jar files.");
        }
        return new DriverLoader(loaderName, urls.toArray(URL[]::new));
    }

    private static boolean isJar(Path file) {
        return file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar");
    }

    private static void close(DriverLoader loader, Path location) {
        try {
            if (loader.driversRead) {
                loader.deregisterDrivers();
            }
        } catch (IOException | ReflectiveOperationException | LinkageError | RuntimeException failure) {
            closeAfterFailure(loader, failure);
            throw new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, "The JDBC drivers at " + location + " could not be taken off the DriverManager.", failure);
        }
        try {
            loader.close();
        } catch (IOException failure) {
            throw new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, "The JDBC driver location " + location + " could not be closed.", failure);
        }
    }

    /** The class loader is closed even when its drivers could not be taken off; a failure of that close goes with the first one. */
    private static void closeAfterFailure(DriverLoader loader, Throwable first) {
        try {
            loader.close();
        } catch (IOException alsoFailed) {
            first.addSuppressed(alsoFailed);
        }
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

    /** Closes the class loaders: the application's context does it (Spring ends an {@code AutoCloseable} bean by {@code close()}), a command that made its own does it by try-with-resources. */
    @Override
    public synchronized void close() {
        closed = true;
        DatabaseException failed = null;
        for (var entry : loaders.entrySet()) {
            try {
                close(entry.getValue(), entry.getKey());
            } catch (DatabaseException failure) {
                if (failed == null) {
                    failed = failure;
                } else {
                    failed.addSuppressed(failure);
                }
            }
        }
        loaders.clear();
        if (failed != null) {
            throw failed;
        }
    }
}
