// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.Credentials;
import io.github.jaeseongs95.commons.test.TestPrivateStorage;

/**
 * The database the person running the tests names. There is no default: the JDBC URL, the account, the file whose first line is its password and the JDBC driver (a jar or a folder
 * of jars) are given. A second, less privileged account is optional.
 *
 * <p>An H2 memory database ({@code jdbc:h2:mem:<name>}) has no server: its password file and driver path may be left out, as {@code DatabaseConnectionConfig} says.
 *
 * @param url JDBC URL of the database
 * @param user the account that owns the schema
 * @param passwordFile file whose first line is the password of {@code user}; {@code null} only for an H2 memory database
 * @param driverPath JDBC driver jar or folder of jars; {@code null} only for an H2 memory database
 * @param applicationUser the less privileged account, if any
 * @param applicationPasswordFile the password file of that account; given exactly when the account is
 */
public record TestDatabaseSettings(String url, String user, @Nullable Path passwordFile, @Nullable Path driverPath, Optional<String> applicationUser,
        Optional<Path> applicationPasswordFile) {
    /** An account that is written into a {@code GRANT} statement. */
    private static final Pattern ACCOUNT = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,62}");
    /** A PostgreSQL URL whose database can be replaced: its name leaves room for the suffixes of the copies and templates. */
    private static final Pattern POSTGRES_URL = Pattern.compile("(jdbc:postgresql://[^/?]+/)([A-Za-z0-9_]{1,40})(\\?.*)?");
    private static final Pattern PLAIN_NAME = Pattern.compile("[A-Za-z0-9_]{1,63}");
    private static final Pattern SQL_SERVER_DATABASE = Pattern.compile("(?i);databaseName=([^;]*)");

    /** Checks that the settings are complete. */
    public TestDatabaseSettings {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(user, "user");
        if (!isMemory(url)) {
            Objects.requireNonNull(passwordFile, "passwordFile");
            Objects.requireNonNull(driverPath, "driverPath");
        }
        Objects.requireNonNull(applicationUser, "applicationUser");
        Objects.requireNonNull(applicationPasswordFile, "applicationPasswordFile");
        if (applicationUser.isPresent() != applicationPasswordFile.isPresent()) {
            throw new IllegalStateException("The application account and its password file are given together or not at all.");
        }
        if (applicationUser.isPresent() && !ACCOUNT.matcher(applicationUser.get()).matches()) {
            throw new IllegalStateException("The application account is a name of letters, digits and underscores that starts with a letter, not: " + applicationUser.get());
        }
    }

    /**
     * Reads the settings of {@code profile}: each one the system property, else the environment variable.
     *
     * @param profile the profile that names the properties and variables
     * @return the settings
     * @throws IllegalStateException if a setting is missing, the URL is not one of a supported database, or a password file is not a file, cannot be read or has no password on its first line
     */
    public static TestDatabaseSettings from(TestDatabaseProfile profile) {
        return from(profile.propertyPrefix(), profile.environmentPrefix(), System::getProperty, System::getenv);
    }

    static TestDatabaseSettings from(String properties, String variables, Function<String, @Nullable String> property, Function<String, @Nullable String> environment) {
        String url = setting(properties + ".url", variables + "_URL", property, environment);
        requireSupported(url, properties + ".url", variables + "_URL");
        String user = setting(properties + ".user", variables + "_USER", property, environment);
        String passwordProperty = properties + ".passwordFile";
        String passwordVariable = variables + "_PASSWORD_FILE";
        String driverProperty = properties + ".driverPath";
        String driverVariable = variables + "_DRIVER_PATH";
        boolean memory = isMemory(url);
        Path passwordFile = (memory ? optional(passwordProperty, passwordVariable, property, environment)
                : Optional.of(setting(passwordProperty, passwordVariable, property, environment))).map(file -> passwordFile(passwordProperty, file)).orElse(null);
        Path driverPath = (memory ? optional(driverProperty, driverVariable, property, environment)
                : Optional.of(setting(driverProperty, driverVariable, property, environment))).map(Path::of).orElse(null);
        Optional<String> applicationUser = optional(properties + ".applicationUser", variables + "_APPLICATION_USER", property, environment);
        String applicationProperty = properties + ".applicationPasswordFile";
        Optional<Path> applicationPasswordFile = optional(applicationProperty, variables + "_APPLICATION_PASSWORD_FILE", property, environment)
                .map(file -> passwordFile(applicationProperty, file));
        return new TestDatabaseSettings(url, user, passwordFile, driverPath, applicationUser, applicationPasswordFile);
    }

    /** A URL of no supported product is named at once. Neither it nor a failure that may quote it is in the message: a URL may carry a secret. */
    private static void requireSupported(String url, String property, String variable) {
        if (url.startsWith("jdbc:")) {
            try {
                DatabaseProduct.ofJdbcUrl(url);
                return;
            } catch (DatabaseException _) {
                // The same refusal as for a text that is no JDBC URL.
            }
        }
        throw new IllegalStateException("The setting " + property + " (or " + variable + ") is not the JDBC URL of a supported database.");
    }

    /** Whether the URL names an H2 database inside this JVM. */
    static boolean isMemory(String url) {
        return url.startsWith("jdbc:h2:mem:");
    }

    /**
     * The password of {@link #user}, for a test that hands it to a program or a driver. Read from the file at each call, as the connection code of the product reads it: the
     * first line without the blanks at its ends and without a byte order mark. It is in no message and not in {@link #toString()}.
     *
     * @return the password; empty for an H2 memory database whose settings name no password file
     * @throws DatabaseException if the file can no longer be read, or is not UTF-8 text
     */
    public String password() {
        return passwordFile == null ? "" : firstLine(passwordFile);
    }

    /**
     * The password of {@link #applicationUser}, read as {@link #password()} reads.
     *
     * @return the password, or empty when the settings name no application account
     * @throws DatabaseException if the file can no longer be read, or is not UTF-8 text
     */
    public Optional<String> applicationPassword() {
        return applicationPasswordFile.map(TestDatabaseSettings::firstLine);
    }

    private static String firstLine(Path file) {
        SecretValue secret = Credentials.read(file, new TestPrivateStorage());
        char[] text = secret.reveal();
        try {
            return new String(text);
        } finally {
            SecretValue.clear(text);
            secret.destroy();
        }
    }

    /**
     * When the settings are made only the first byte of a password file is looked at, so that a wrong setting is named at once, and nothing of the content is in a message.
     */
    private static Path passwordFile(String property, String value) {
        Path file = Path.of(value);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("The password file of " + property + " is not a file: " + file);
        }
        int first;
        try (InputStream content = Files.newInputStream(file)) {
            first = content.read();
        } catch (IOException unreadable) {
            throw new IllegalStateException("The password file of " + property + " cannot be read: " + file, unreadable);
        }
        if (first < 0 || first == '\r' || first == '\n') {
            throw new IllegalStateException("The password file of " + property + " has no password on its first line: " + file);
        }
        return file;
    }

    static Optional<String> optional(String property, String variable, Function<String, @Nullable String> properties, Function<String, @Nullable String> environment) {
        String value = properties.apply(property);
        if (value == null || value.isBlank()) {
            value = environment.apply(variable);
        }
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    /** A setting of the test database: the system property, else the environment variable; neither is an error, so that a run without a database never guesses one. */
    static String setting(String property, String variable, Function<String, @Nullable String> properties, Function<String, @Nullable String> environment) {
        return optional(property, variable, properties, environment).orElseThrow(() -> new IllegalStateException(
                "The test database is not configured: " + property + " (or the environment variable " + variable + ") is not set. "
                        + "Run the tests that need it with the Gradle wrapper (gradlew, or gradlew.bat on Windows): databaseTest, on the repository's test database "
                        + "or on another one named by the -P properties of the same names for the JDBC URL, the account and the password file (the build gives the driver path)."));
    }

    /** The name of the database a JDBC URL names, for a message: nothing of the URL's options, where a secret may be. */
    static String databaseName(String url) {
        Matcher named = SQL_SERVER_DATABASE.matcher(url);
        if (named.find()) {
            return named.group(1);
        }
        int options = 0;
        while (options < url.length() && url.charAt(options) != '?' && url.charAt(options) != ';') {
            options++;
        }
        String path = url.substring(0, options);
        int slash = path.lastIndexOf('/');
        if (slash < 0) {
            return path.substring(path.lastIndexOf(':') + 1);
        }
        String last = path.substring(slash + 1);
        int colon = last.indexOf(':');
        return colon < 0 ? last : last.substring(0, colon);
    }

    /** The database of a PostgreSQL URL of the plain form, whose copies can be made beside it; empty for any other URL. */
    Optional<String> baseDatabase() {
        Matcher parts = POSTGRES_URL.matcher(url);
        return parts.matches() ? Optional.of(parts.group(2)) : Optional.empty();
    }

    /** {@link #url} with another database, its options kept. */
    String urlOf(String database) {
        Matcher parts = POSTGRES_URL.matcher(url);
        if (!parts.matches()) {
            throw new IllegalStateException("The JDBC URL is not a PostgreSQL URL with one plain database name.");
        }
        if (!PLAIN_NAME.matcher(database).matches()) {
            throw new IllegalArgumentException("not a plain database name: " + database);
        }
        return parts.group(1) + database + (parts.group(3) == null ? "" : parts.group(3));
    }

    /** The URL is left out: a URL that was not yet checked may carry a secret. */
    @Override
    public String toString() {
        return "TestDatabaseSettings[user=" + user + ", applicationUser=" + applicationUser.orElse("none") + "]";
    }
}
