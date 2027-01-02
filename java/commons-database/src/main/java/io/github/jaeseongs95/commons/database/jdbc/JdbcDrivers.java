// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.StringTokenizer;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import java.util.zip.ZipException;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.JdbcUrlPassword;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * The JDBC driver of a database, which the user provides: no vendor driver is shipped. The jars are never read where the user keeps them: each is copied from one open channel
 * into a private folder of the request ({@link DriverCopies}), the digest of the copy is compared with the one asked for, and a class loader of its own (its parent is the
 * platform class loader, so no driver of the application's class path can stand in) reads the copies. A swap of the user's file after the check therefore does not change what
 * runs. {@link java.sql.DriverManager}, the JVM's global list of drivers, is not asked.
 *
 * <p>A jar may name others in the {@code Class-Path} of its manifest. The jars of one request are copied under their own names into one folder, so such a name finds a jar of
 * the request. A name that points outside that folder is refused ({@link DriverFailure#CLASS_PATH_OUTSIDE}), since what it finds there was never pinned.
 *
 * <p>Make it a bean of the application: a class loader lives as long as the application and is closed with it, so a driver is read once however many connections and pools use it.
 *
 * <p>A JDBC 4 driver still puts itself on that global list when its class is loaded (pgjdbc's does), and the list holds the driver's class, and so its class loader, for as long
 * as the JVM runs. So a close takes those registrations off before it closes the class loader ({@link DriverDeregistration}): a closed driver leaves nothing global behind, and
 * a JVM that opens and closes many (a test run per mutation does) does not keep a copy of the driver for each.
 *
 * <p>A refusal is a {@link DatabaseException} whose details say why ({@link DriverFailure}).
 */
public final class JdbcDrivers implements AutoCloseable {
    /** The jars of a folder are read in the order of their names' UTF-16 code units, the same on every OS (a Windows {@code Path} puts {@code a.jar} before {@code B.jar}, a Unix one after it). */
    private static final Comparator<Path> BY_FILE_NAME = Comparator.comparing(file -> String.valueOf(file.getFileName()));

    /** What makes two requests the same driver. */
    private record Key(List<PinnedJar> jars, @Nullable String driverClassName) {
    }

    /** One class loader, the folder and jar copies it reads, their digests and the drivers found in it. */
    private static final class Loaded {
        private @Nullable Path folder;
        private final List<Path> copies = new ArrayList<>();
        private final List<PinnedJar> digests = new ArrayList<>();
        private @Nullable DriverLoader loader;
        private List<Driver> drivers = List.of();
        private int holds;
    }

    /** Guarded, with {@link #closed}, by this object's monitor: no driver is looked for while the loaders are being closed, nor after. */
    private final Map<Key, Loaded> loaded = new LinkedHashMap<>();
    private boolean closed;
    private final String loaderName;
    private final DriverCopies copies;

    /**
     * Creates a driver loader registry.
     *
     * @param loaderName the name of the class loaders of the drivers ({@link ClassLoader#getName()}), which stack traces and dumps show
     * @param copies says where the private copies of the jars are put
     */
    public JdbcDrivers(String loaderName, DriverCopies copies) {
        this.loaderName = loaderName;
        this.copies = copies;
    }

    /**
     * The driver of the application's class path that accepts {@code url}, for a database inside this JVM (an H2 memory database), where the application brings the driver as a
     * library of its own. No class is named: the {@code java.sql.Driver} service is asked.
     */
    static Driver onClassPath(String url) {
        List<Driver> drivers;
        try {
            drivers = ServiceLoader.load(Driver.class).stream().map(ServiceLoader.Provider::get).toList();
        } catch (ServiceConfigurationError broken) {
            throw refused(DriverFailure.NOT_INSTANTIABLE, "A JDBC driver of the class path could not be loaded.", Map.of(), broken);
        }
        if (drivers.isEmpty()) {
            throw refused(DriverFailure.NO_SERVICE, "The class path announces no JDBC driver: name the driver's jar, or add the driver to the class path.", Map.of(), null);
        }
        return accepting(drivers, url);
    }

    /**
     * The jars at {@code location}: the file, or the jar files of the folder in the order of their names.
     *
     * @param location the driver jar or directory of jars
     * @return the jars, absolute and normalized, at least one
     * @throws DatabaseException DB_DRIVER_NOT_FOUND when there is no jar there or the folder cannot be read
     */
    public static List<Path> jarsAt(Path location) {
        Path at = location.toAbsolutePath().normalize();
        List<Path> jars = List.of();
        if (Files.isDirectory(at)) {
            try (Stream<Path> files = Files.list(at)) {
                jars = files.filter(Files::isRegularFile).filter(JdbcDrivers::isJar).sorted(BY_FILE_NAME).toList();
            } catch (IOException unreadable) {
                throw refused(DriverFailure.CANNOT_READ, "The JDBC driver location " + at + " cannot be read.", Map.of("jar", at), unreadable);
            }
        } else if (Files.isRegularFile(at)) {
            jars = List.of(at);
        }
        if (jars.isEmpty()) {
            throw refused(DriverFailure.MISSING, "The JDBC driver location " + at + " is not a jar file or a folder that holds jar files.", Map.of("jar", at), null);
        }
        return jars;
    }

    /**
     * The driver of a jar, or of a folder of jars, that accepts {@code url}: the jars as they are now, by the {@code java.sql.Driver} service they announce. It is held until
     * {@link #close}.
     */
    synchronized Driver find(Path location, String url) {
        requireOpen();
        List<PinnedJar> pinned = jarsAt(location).stream().map(jar -> new PinnedJar(jar, digestOf(jar, jar, DriverFailure.CANNOT_READ))).toList();
        return hold(new DriverRequest(pinned, null, url)).driver();
    }

    /**
     * Checks a driver for its registration: loads it as {@link #load} does, asks it about the URL, and closes it again.
     *
     * @param jars the jars, in the order of the class path
     * @param className the class of the driver, or {@code null} to take the {@code java.sql.Driver} service of the jars that takes the URL
     * @param url the JDBC URL the driver must take
     * @return the jars with the digests of the copies that were checked
     * @throws DatabaseException as {@link #load}
     * @throws IllegalStateException after {@link #close}
     */
    public synchronized List<PinnedJar> describe(List<Path> jars, @Nullable String className, String url) {
        requireOpen();
        Objects.requireNonNull(url, "url");
        Loaded opened = open(List.copyOf(jars), null, className);
        try {
            accepting(opened.drivers, url);
        } catch (RuntimeException | Error refused) {
            closeAfter(opened, refused);
            throw refused;
        }
        close(opened);
        return List.copyOf(opened.digests);
    }

    /**
     * Loads the driver of a request, or gives the one already loaded from the same jars, digests and class. In order, jar by jar: the path is absolute, normalized and a
     * readable regular file; it is copied, and is the same file after the copy as before it; the copy has the pinned digest; the copy is a jar with entries whose
     * {@code Class-Path} stays in the folder of the copies. Then the class loader reads the copies, the named class (or the service that takes the URL) is the driver, and
     * the driver takes the URL when one is named. A request that fails leaves no class loader and no copy behind.
     *
     * @param request the jars, the class and the URL
     * @return the loaded driver
     * @throws DatabaseException DB_DRIVER_NOT_FOUND, DB_DRIVER_DIGEST_MISMATCH or DB_DRIVER_REJECTS_URL
     * @throws IllegalStateException after {@link #close}
     */
    public synchronized LoadedJdbcDriver load(DriverRequest request) {
        Hold hold = hold(request);
        return new LoadedJdbcDriver(hold.driver(), () -> release(hold.key(), hold.held()));
    }

    /** Loads the driver of a request, or takes the one already loaded, and counts one more hold on it: it stays until that hold is released or {@link #close}. */
    private synchronized Hold hold(DriverRequest request) {
        requireOpen();
        Key key = new Key(request.jars(), request.driverClassName());
        Loaded known = loaded.get(key);
        if (known == null) {
            known = open(request.jars().stream().map(PinnedJar::jar).toList(), request.jars(), request.driverClassName());
            loaded.put(key, known);
        }
        Loaded held = known;
        String url = request.url();
        Driver driver;
        try {
            driver = url == null ? held.drivers.getFirst() : accepting(held.drivers, url);
        } catch (RuntimeException | Error refused) {
            if (held.holds == 0 && loaded.remove(key, held)) {
                closeAfter(held, refused);
            }
            throw refused;
        }
        held.holds++;
        return new Hold(key, held, driver);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The JDBC drivers are closed: a class loader opened now would never be closed.");
        }
    }

    /** The loader over private copies of the jars; the digests are compared with {@code pins} when they are given. */
    private Loaded open(List<Path> jars, @Nullable List<PinnedJar> pins, @Nullable String className) {
        Loaded opened = new Loaded();
        try {
            if (jars.isEmpty()) {
                throw refused(DriverFailure.MISSING, "No JDBC driver jar is named.", Map.of(), null);
            }
            List<URL> urls = new ArrayList<>();
            for (int at = 0; at < jars.size(); at++) {
                Path jar = jars.get(at);
                Path copy = privateCopy(jar, opened);
                String actual = digestOf(copy, jar, DriverFailure.COPY_NOT_READ);
                if (pins != null && !actual.equalsIgnoreCase(pins.get(at).sha256())) {
                    String expected = pins.get(at).sha256();
                    throw refused(DriverFailure.DIGEST_MISMATCH, "The JDBC driver jar " + jar + " has the SHA-256 " + actual + " and not the registered " + expected + ".",
                            Map.of("jar", jar, "expected", expected, "actual", actual), null);
                }
                opened.digests.add(new PinnedJar(jar, actual));
                requireArchive(copy, jar);
                urls.add(copy.toUri().toURL());
            }
            DriverLoader loader = new DriverLoader(loaderName, urls.toArray(URL[]::new));
            opened.loader = loader;
            loader.driversRead = true; // set before the first driver class is loaded: a driver whose loading fails half way may have registered already
            opened.drivers = drivers(loader, jars, className);
            return opened;
        } catch (IOException unreadable) {
            DatabaseException refused = refused(DriverFailure.COPY_NOT_READ, "A copy of a JDBC driver jar has no URL.", Map.of(), unreadable);
            closeAfter(opened, refused);
            throw refused;
        } catch (RuntimeException | Error refused) {
            closeAfter(opened, refused);
            throw refused;
        }
    }

    private Path privateCopy(Path jar, Loaded opened) {
        requireUsablePath(jar);
        Path copy;
        try {
            Path folder = opened.folder;
            if (folder == null) {
                folder = copies.newFolder();
                opened.folder = folder;
            }
            copy = copies.newFile(folder, String.valueOf(jar.getFileName()));
        } catch (IOException notMade) {
            throw refused(DriverFailure.COPY_NOT_MADE, "A private copy of the JDBC driver jar " + jar + " cannot be made.", Map.of("jar", jar), notMade);
        }
        opened.copies.add(copy);
        copy(jar, copy);
        return copy;
    }

    private static void requireUsablePath(Path jar) {
        Map<String, Object> details = Map.of("jar", jar);
        if (!jar.isAbsolute()) {
            throw refused(DriverFailure.NOT_ABSOLUTE, "The JDBC driver jar " + jar + " is not an absolute path.", details, null);
        }
        if (!jar.equals(jar.normalize())) {
            throw refused(DriverFailure.DOT_SEGMENTS, "The path of the JDBC driver jar " + jar + " holds . or .. segments.", details, null);
        }
        if (Files.isDirectory(jar)) {
            throw refused(DriverFailure.IS_DIRECTORY, "The JDBC driver jar " + jar + " is a directory.", details, null);
        }
        if (!Files.isRegularFile(jar)) {
            throw refused(DriverFailure.MISSING, "The JDBC driver jar " + jar + " is not there or is not a regular file.", details, null);
        }
        if (!Files.isReadable(jar)) {
            throw refused(DriverFailure.UNREADABLE, "The JDBC driver jar " + jar + " is not readable.", details, null);
        }
    }

    /**
     * One open channel. The attributes of the path right after the open and after the read tell whether the file stayed the same one while it was read (the JDK gives them by
     * path, not of a channel).
     */
    private static void copy(Path jar, Path copy) {
        try (SeekableByteChannel channel = Files.newByteChannel(jar, StandardOpenOption.READ)) {
            BasicFileAttributes before = Files.readAttributes(jar, BasicFileAttributes.class);
            if (!before.isRegularFile()) {
                throw refused(DriverFailure.NOT_REGULAR, "The JDBC driver jar " + jar + " is not a regular file.", Map.of("jar", jar), null);
            }
            long length = transfer(Channels.newInputStream(channel), jar, copy);
            BasicFileAttributes after = Files.readAttributes(jar, BasicFileAttributes.class);
            if (!Objects.equals(before.fileKey(), after.fileKey()) || before.size() != after.size() || length != after.size()
                    || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
                throw refused(DriverFailure.CHANGED_WHILE_READ, "The JDBC driver jar " + jar + " changed while it was read.", Map.of("jar", jar), null);
            }
        } catch (IOException unreadable) {
            throw cannotRead(jar, unreadable);
        }
    }

    /** A failure of the read and one of the copy are refused apart, so the two are never taken for each other. */
    private static long transfer(InputStream in, Path jar, Path copy) {
        try (OutputStream out = Files.newOutputStream(copy)) {
            byte[] piece = new byte[8192];
            long length = 0;
            for (int read = readPiece(in, jar, piece); read >= 0; read = readPiece(in, jar, piece)) {
                out.write(piece, 0, read);
                length += read;
            }
            return length;
        } catch (IOException failure) {
            throw notWritten(jar, failure);
        }
    }

    private static int readPiece(InputStream in, Path jar, byte[] piece) {
        try {
            return in.read(piece);
        } catch (IOException unreadable) {
            throw cannotRead(jar, unreadable);
        }
    }

    private static DatabaseException cannotRead(Path jar, IOException cause) {
        return refused(DriverFailure.CANNOT_READ, "The JDBC driver jar " + jar + " cannot be read.", Map.of("jar", jar), cause);
    }

    private static DatabaseException notWritten(Path jar, IOException cause) {
        return refused(DriverFailure.COPY_NOT_WRITTEN, "The private copy of the JDBC driver jar " + jar + " cannot be written.", Map.of("jar", jar), cause);
    }

    private static String digestOf(Path file, Path jar, DriverFailure unreadableAs) {
        try (InputStream in = Files.newInputStream(file)) {
            return HexFormat.of().formatHex(Digests.sha256(in));
        } catch (IOException unreadable) {
            throw refused(unreadableAs, "The JDBC driver jar " + jar + " cannot be read.", Map.of("jar", jar), unreadable);
        }
    }

    /** A jar with at least one entry, whose manifest names no path outside the folder of the copy. */
    private static void requireArchive(Path copy, Path jar) {
        try (JarFile archive = new JarFile(copy.toFile(), false)) {
            if (archive.size() == 0) {
                throw refused(DriverFailure.EMPTY_ARCHIVE, "The JDBC driver jar " + jar + " is an empty archive.", Map.of("jar", jar), null);
            }
            Manifest manifest = archive.getManifest();
            String classPath = manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
            if (classPath == null) {
                return;
            }
            // The names are separated as URLClassLoader separates them (a StringTokenizer of its default delimiters).
            for (StringTokenizer names = new StringTokenizer(classPath); names.hasMoreTokens();) {
                String name = names.nextToken();
                if (!staysInFolder(copy, name)) {
                    throw refused(DriverFailure.CLASS_PATH_OUTSIDE, "The Class-Path of the JDBC driver jar " + jar + " names " + name + ", outside the jars of the driver.",
                            Map.of("jar", jar), null);
                }
            }
        } catch (ZipException notAnArchive) {
            throw refused(DriverFailure.NOT_ARCHIVE, "The JDBC driver jar " + jar + " is not a jar.", Map.of("jar", jar), notAnArchive);
        } catch (IOException unreadable) {
            throw refused(DriverFailure.COPY_NOT_READ, "The copy of the JDBC driver jar " + jar + " cannot be read.", Map.of("jar", jar), unreadable);
        }
    }

    /**
     * Whether a {@code Class-Path} name is a relative URL that stays in the folder of {@code copy}. It is judged by the file path it stands for, with its percent-encoding
     * undone, as the class loader opens it; what cannot be judged so does not stay.
     */
    private static boolean staysInFolder(Path copy, String name) {
        try {
            URI written = new URI(name);
            String path = written.getPath();
            if (written.isAbsolute() || written.getRawAuthority() != null || path == null || path.startsWith("/")) {
                return false;
            }
            Path folder = Objects.requireNonNull(copy.toAbsolutePath().normalize().getParent(), "a copy is in a folder");
            return Path.of(copy.toUri().resolve(written)).normalize().startsWith(folder);
        } catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException unjudged) {
            return false;
        }
    }

    private static List<Driver> drivers(DriverLoader loader, List<Path> jars, @Nullable String className) {
        Path first = jars.getFirst();
        List<Driver> found = new ArrayList<>();
        if (className != null) {
            Map<String, Object> details = Map.of("jar", first, "className", className);
            try {
                Class<?> type = Class.forName(className, false, loader);
                if (!Driver.class.isAssignableFrom(type)) {
                    throw refused(DriverFailure.NOT_A_DRIVER, "The class " + className + " is not a java.sql.Driver.", details, null);
                }
                found.add((Driver) type.getConstructor().newInstance());
            } catch (ClassNotFoundException absent) {
                throw refused(DriverFailure.CLASS_NOT_IN_JAR, "The class " + className + " is not in " + jars + ".", details, absent);
            } catch (NoSuchMethodException none) {
                throw refused(DriverFailure.NO_CONSTRUCTOR, "The class " + className + " has no public constructor without parameters.", details, none);
            } catch (ReflectiveOperationException | LinkageError broken) {
                throw refused(DriverFailure.NOT_INSTANTIABLE, "The class " + className + " of " + jars + " cannot be made.", details, broken);
            }
            return found;
        }
        try {
            for (Driver driver : ServiceLoader.load(Driver.class, loader)) {
                found.add(driver);
            }
        } catch (ServiceConfigurationError | LinkageError broken) {
            throw refused(DriverFailure.NOT_INSTANTIABLE, "A JDBC driver at " + jars + " could not be loaded.", Map.of("jar", first), broken);
        }
        if (found.isEmpty()) {
            throw refused(DriverFailure.NO_SERVICE,
                    "No JDBC driver is at " + jars + ": a jar or a folder of jars that holds a java.sql.Driver service (META-INF/services/java.sql.Driver) is needed.",
                    Map.of("jar", first), null);
        }
        return found;
    }

    private static Driver accepting(List<Driver> drivers, String url) {
        String shown = JdbcUrlPassword.mask(url);
        List<String> names = new ArrayList<>();
        for (Driver driver : drivers) {
            String name = driver.getClass().getName();
            names.add(name);
            try {
                if (driver.acceptsURL(url)) {
                    return driver;
                }
            } catch (SQLException failure) {
                throw refused(DriverFailure.URL_UNREADABLE, "The driver " + name + " could not tell whether it accepts the JDBC URL.",
                        Map.of("className", name, "url", shown), failure);
            }
        }
        String found = String.join(", ", names);
        throw refused(DriverFailure.URL_REFUSED,
                "None of the JDBC drivers accepts the JDBC URL (drivers found: " + found + "). The URL's form is that of another database or driver.",
                Map.of("className", found, "url", shown), null);
    }

    private static boolean isJar(Path file) {
        return String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private static DatabaseException refused(DriverFailure reason, String message, Map<String, Object> details, @Nullable Throwable cause) {
        Map<String, Object> all = new LinkedHashMap<>(details);
        all.put("reason", reason);
        return new DatabaseException(reason.failure(), null, DatabaseException.Effect.NONE, message, cause, all);
    }

    private record Hold(Key key, Loaded held, Driver driver) {
    }

    private synchronized void release(Key key, Loaded held) {
        held.holds--;
        if (held.holds == 0 && loaded.remove(key, held)) {
            close(held);
        }
    }

    /** Closes what failed to load; a failure of that is added to the reason, which stays the one thrown. */
    private void closeAfter(Loaded held, Throwable reason) {
        try {
            close(held);
        } catch (DatabaseException closeFailed) {
            reason.addSuppressed(closeFailed);
        }
    }

    /** Drivers off the global list, the class loader closed, the copies and their folder removed; each step is tried whatever the one before it did. */
    private void close(Loaded held) {
        DatabaseException failed = null;
        DriverLoader loader = held.loader;
        if (loader != null) {
            try {
                if (loader.driversRead) {
                    loader.deregisterDrivers();
                }
            } catch (IOException | ReflectiveOperationException | LinkageError | RuntimeException failure) {
                failed = notClosed("The JDBC drivers could not be taken off the DriverManager.", failure);
            }
            try {
                loader.close();
            } catch (IOException failure) {
                failed = with(failed, notClosed("The class loader of a JDBC driver could not be closed.", failure));
            }
        }
        List<Path> made = new ArrayList<>(held.copies);
        Path folder = held.folder;
        if (folder != null) {
            made.add(folder);
        }
        for (Path copy : made) {
            try {
                copies.discard(copy);
            } catch (IOException failure) {
                failed = with(failed, notClosed("The copy " + copy + " of a JDBC driver jar could not be removed.", failure));
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    private static DatabaseException notClosed(String message, Throwable cause) {
        return new DatabaseException(DatabaseFailure.DB_DRIVER_NOT_FOUND, message, cause);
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
