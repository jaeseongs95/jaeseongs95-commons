// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecSpec;
import org.gradle.work.DisableCachingByDefault;

/**
 * Signs a jar with the JDK's {@code jarsigner} (<a href="https://docs.oracle.com/en/java/javase/25/docs/specs/man/jarsigner.html">jarsigner reference</a>) into the output folder, under the same file name, with its sha256
 * beside it. The key store, the alias and the passwords are given by Gradle properties or environment variables and are stored nowhere: the passwords reach jarsigner through its
 * environment ({@code -storepass:env}), never its command line, and are read only when the task runs.
 *
 * <p>The names start with the consumer's prefixes: {@code <prefix>} is the Gradle property {@code commons.propertyPrefix} (by default {@code commons}), {@code <PREFIX>} the Gradle
 * property {@code commons.environmentPrefix} (by default the property prefix in upper case). The settings are {@code <prefix>.sign.keystore}, {@code .alias}, {@code .storepass},
 * {@code .keypass}, {@code .storetype} and {@code .tsa}, or the variables {@code <PREFIX>_SIGN_KEYSTORE}, {@code _ALIAS}, {@code _STOREPASS}, {@code _KEYPASS}, {@code _STORETYPE}
 * and {@code _TSA}.
 */
@DisableCachingByDefault(because = "The signature depends on a key and a timestamp authority that are not inputs, being secrets read only when the task runs")
public abstract class SignJarTask extends DefaultTask {
    /** Creates the task; instantiated by Gradle. */
    public SignJarTask() {
    }

    /** A setting: the task's own value, else the Gradle property, else the environment variable; empty when none is given. It is read when the task runs, so no secret is configuration. */
    static String setting(Property<String> own, ProviderFactory providers, String name, String variable) {
        return own.orElse(providers.gradleProperty(name)).orElse(providers.environmentVariable(variable)).getOrElse("");
    }

    /**
     * The unsigned input JAR to sign.
     *
     * @return property holding the unsigned input JAR file
     */
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getUnsignedJar();

    /**
     * The directory where the signed JAR and its {@code .sha256} checksum file are written.
     *
     * @return property holding the output directory
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Path to the signing keystore; falls back to the Gradle property or environment variable when unset.
     *
     * @return property holding the keystore path
     */
    @Internal
    public abstract Property<String> getKeystore();

    /**
     * Signing key alias inside the keystore; falls back to the Gradle property or environment variable when unset.
     *
     * @return property holding the signing key alias
     */
    @Internal
    public abstract Property<String> getAlias();

    /**
     * Keystore password; falls back to the Gradle property or environment variable when unset.
     *
     * @return property holding the keystore password
     */
    @Internal
    public abstract Property<String> getStorePassword();

    /**
     * The password of the key; the store's when not given (a PKCS12 store has one password).
     *
     * @return property holding the key password
     */
    @Internal
    public abstract Property<String> getKeyPassword();

    /**
     * Optional keystore type (such as {@code PKCS12}); falls back to the Gradle property or environment variable when unset.
     *
     * @return property holding the keystore type
     */
    @Internal
    public abstract Property<String> getStoreType();

    /**
     * The URL of a timestamp authority ({@code https://} or {@code http://}); without one the signature carries no timestamp.
     *
     * @return property holding the timestamp authority URL
     */
    @Internal
    public abstract Property<String> getTimestampAuthority();

    /**
     * Gradle process execution service used to invoke {@code jarsigner}.
     *
     * @return injected process execution service
     */
    @Inject
    protected abstract ExecOperations getExecOperations();

    /**
     * Gradle provider factory used to read signing settings lazily at execution time.
     *
     * @return injected Gradle provider factory
     */
    @Inject
    protected abstract ProviderFactory getProviders();

    /** Signs the unsigned JAR with {@code jarsigner} and writes its SHA-256 checksum file. */
    @TaskAction
    public void sign() {
        ProviderFactory providers = getProviders();
        ConsumerSettings settings = new ConsumerSettings(providers);
        String keystore = setting(getKeystore(), providers, settings.name("sign.keystore"), settings.variable("SIGN_KEYSTORE"));
        String alias = setting(getAlias(), providers, settings.name("sign.alias"), settings.variable("SIGN_ALIAS"));
        String storePassword = setting(getStorePassword(), providers, settings.name("sign.storepass"), settings.variable("SIGN_STOREPASS"));
        String keyPassword = setting(getKeyPassword(), providers, settings.name("sign.keypass"), settings.variable("SIGN_KEYPASS"));
        String storeType = setting(getStoreType(), providers, settings.name("sign.storetype"), settings.variable("SIGN_STORETYPE"));
        String timestampAuthority = setting(getTimestampAuthority(), providers, settings.name("sign.tsa"), settings.variable("SIGN_TSA"));
        // The variables through which the passwords reach jarsigner.
        String storePasswordVariable = settings.variable("JARSIGNER_STOREPASS");
        String keyPasswordVariable = settings.variable("JARSIGNER_KEYPASS");
        List<String> missing = new ArrayList<>();
        require(keystore, settings.name("sign.keystore") + " (" + settings.variable("SIGN_KEYSTORE") + ")", missing);
        require(alias, settings.name("sign.alias") + " (" + settings.variable("SIGN_ALIAS") + ")", missing);
        require(storePassword, settings.name("sign.storepass") + " (" + settings.variable("SIGN_STOREPASS") + ")", missing);
        if (!missing.isEmpty()) {
            throw new GradleException("Signing needs these Gradle properties or environment variables: " + String.join(", ", missing));
        }
        requireSafeFilePath(settings.name("sign.keystore"), keystore);
        requireSafeOptionValue(settings.name("sign.alias"), alias);
        if (!storeType.isBlank()) {
            requireSafeOptionValue(settings.name("sign.storetype"), storeType);
            if (!STORE_TYPE_NAME.matcher(storeType).matches()) {
                throw new GradleException(settings.name("sign.storetype") + " is not a valid keystore type name: '" + storeType + "'");
            }
        }
        if (!timestampAuthority.isBlank()) {
            requireSafeOptionValue(settings.name("sign.tsa"), timestampAuthority);
            URI tsaUri;
            try {
                tsaUri = URI.create(timestampAuthority);
            } catch (IllegalArgumentException invalid) {
                throw new GradleException(settings.name("sign.tsa") + " must be a valid https or http URL without user info.", invalid);
            }
            String scheme = tsaUri.getScheme();
            String host = tsaUri.getHost();
            if ((!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
                    || host == null || host.isBlank() || tsaUri.getRawUserInfo() != null) {
                throw new GradleException(settings.name("sign.tsa") + " must be an https or http URL with a host and no user info.");
            }
        }
        Path keystorePath = Path.of(keystore).toAbsolutePath().normalize();
        Path unsigned = getUnsignedJar().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path folder = getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path signed = folder.resolve(unsigned.getFileName().toString()).toAbsolutePath().normalize();
        Path checksum = folder.resolve(unsigned.getFileName() + ".sha256");
        requireSafeFilePath("keystore path", keystorePath.toString());
        requireSafeFilePath("unsigned jar path", unsigned.toString());
        requireSafeFilePath("signed jar path", signed.toString());
        try {
            Files.createDirectories(folder);
            if (signed.equals(unsigned) || (Files.exists(signed) && Files.isSameFile(unsigned, signed))) {
                throw new GradleException("Output directory must not overwrite the unsigned jar: " + unsigned);
            }
            // What an earlier run made is not left to be taken for the result of this one.
            Files.deleteIfExists(signed);
            Files.deleteIfExists(checksum);
            List<String> command = new ArrayList<>(List.of(jarsigner(),
                    "-J-Duser.language=en", "-J-Duser.country=US", "-J-Duser.script=", "-J-Duser.variant=",
                    "-keystore", keystorePath.toString(),
                    "-storepass:env", storePasswordVariable, "-keypass:env", keyPasswordVariable));
            if (!storeType.isBlank()) {
                command.addAll(List.of("-storetype", storeType));
            }
            if (!timestampAuthority.isBlank()) {
                command.addAll(List.of("-tsa", timestampAuthority));
            }
            command.addAll(List.of("-signedjar", signed.toString(), unsigned.toString(), alias));
            getExecOperations().exec(spec -> {
                spec.commandLine(command);
                clearConflictingJvmEnvironment(spec);
                clearEnvironmentVariables(spec, List.of(storePasswordVariable, keyPasswordVariable));
                spec.environment(storePasswordVariable, storePassword);
                spec.environment(keyPasswordVariable, keyPassword.isEmpty() ? storePassword : keyPassword);
            });
            Files.writeString(checksum, SignedJars.sha256(signed) + "  " + signed.getFileName() + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** JCA keystore type names (such as {@code PKCS12}, {@code JKS}, {@code DKS}). */
    private static final Pattern STORE_TYPE_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9._-]*$");

    /** Environment variables that could inject JVM options (including locale overrides) into the child {@code jarsigner} JVM without stripping OS charset variables such as {@code LANG}. */
    private static final List<String> CONFLICTING_JVM_ENV_VARS = List.of(
            "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS");

    /**
     * Every CLI option string compared via {@link Collator#PRIMARY} in JDK {@code sun.security.tools.jarsigner.Main#parseArgs}. Because {@code Collator.PRIMARY} assigns zero
     * primary weight to ASCII {@code '-'} and whitespace, plain ASCII values such as {@code "conf"}, {@code "verify"}, or {@code "debug"} — as well as combining-mark or
     * non-ASCII-space variants — compare equal to {@code -conf}, {@code -verify}, or {@code -debug} in {@code jarsigner}.
     */
    private static final List<String> JARSIGNER_OPTIONS = List.of(
            "-sign", "-verify", "-conf", "-keystore", "-storepass", "-storetype",
            "-providerName", "-provider", "-providerClass", "-providerArg", "-addprovider", "-providerpath",
            "-protected", "-certchain", "-tsapolicyid", "-tsadigestalg", "-debug", "-keypass",
            "-sigfile", "-signedjar", "-tsa", "-tsacert", "-sectionsonly", "-internalsf",
            "-version", "-verbose", "-sigalg", "-digestalg", "-certs", "-strict",
            "-?", "-h", "-help", "--help", "-revCheck");

    /** Removes JVM option and locale environment overrides case-insensitively before invoking child {@code jarsigner}. */
    static void clearConflictingJvmEnvironment(ExecSpec spec) {
        clearEnvironmentVariables(spec, CONFLICTING_JVM_ENV_VARS);
    }

    private static void clearEnvironmentVariables(ExecSpec spec, List<String> names) {
        spec.getEnvironment().keySet().removeIf(key -> matchesAnyIgnoreCase(key, names));
    }

    private static boolean matchesAnyIgnoreCase(String candidate, List<String> names) {
        for (String name : names) {
            if (name.equalsIgnoreCase(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates a file path passed to {@code jarsigner}. Allows internal ASCII spaces and Unicode combining marks (such as decomposed NFD paths), while rejecting empty values,
     * leading/trailing whitespace, control/format/ignorable characters, non-ASCII spaces, leading dashes, and any value matching a {@code jarsigner} option under primary collation.
     */
    static void requireSafeFilePath(String name, String value) {
        requireSafeArgument(name, value, true);
    }

    /**
     * Validates a non-path option value (such as key alias, store type, or timestamp authority URL) passed to {@code jarsigner}. Rejects empty values, whitespace, control, format,
     * combining marks, ignorable characters, leading dashes or punctuation, and any value matching a {@code jarsigner} option under primary collation.
     */
    static void requireSafeOptionValue(String name, String value) {
        requireSafeArgument(name, value, false);
    }

    private static void requireSafeArgument(String name, String value, boolean filePath) {
        if (value.isEmpty()) {
            throw new GradleException(name + " must not be empty");
        }
        if (Character.isWhitespace(value.codePointAt(0)) || Character.isWhitespace(value.codePointBefore(value.length()))) {
            throw new GradleException(name + " must not start or end with whitespace");
        }
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            int type = Character.getType(codePoint);
            boolean combiningMark = type == Character.NON_SPACING_MARK
                    || type == Character.ENCLOSING_MARK
                    || type == Character.COMBINING_SPACING_MARK;
            boolean forbiddenSpace = (type == Character.SPACE_SEPARATOR || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR)
                    && !(filePath && codePoint == ' ');
            if (Character.isISOControl(codePoint)
                    || type == Character.FORMAT
                    || (!filePath && combiningMark)
                    || Character.isIdentifierIgnorable(codePoint)
                    || forbiddenSpace) {
                throw new GradleException(name + " contains a disallowed control, combining, format, or whitespace character");
            }
            index += Character.charCount(codePoint);
        }
        int first = value.codePointAt(0);
        int firstType = Character.getType(first);
        if (first == '-' || firstType == Character.DASH_PUNCTUATION) {
            throw new GradleException(name + " must not start with '-': '" + value + "'");
        }
        if (!filePath && isLeadingPunctuation(firstType)) {
            throw new GradleException(name + " must not start with punctuation: '" + value + "'");
        }
        int colon = value.indexOf(':');
        List<String> candidates = colon > 0 ? List.of(value, value.substring(0, colon)) : List.of(value);
        for (Collator collator : primaryCollators()) {
            for (String candidate : candidates) {
                for (String option : JARSIGNER_OPTIONS) {
                    if (collator.compare(candidate, option) == 0) {
                        throw new GradleException(name + " must not match a jarsigner CLI option under primary collation: '" + value + "'");
                    }
                }
            }
        }
    }

    private static boolean isLeadingPunctuation(int type) {
        return type == Character.DASH_PUNCTUATION
                || type == Character.CONNECTOR_PUNCTUATION
                || type == Character.START_PUNCTUATION
                || type == Character.END_PUNCTUATION
                || type == Character.INITIAL_QUOTE_PUNCTUATION
                || type == Character.FINAL_QUOTE_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION;
    }

    private static List<Collator> primaryCollators() {
        List<Collator> collators = new ArrayList<>(2);
        for (Locale locale : new Locale[] {Locale.US, Locale.ROOT}) {
            Collator collator = Collator.getInstance(locale);
            collator.setStrength(Collator.PRIMARY);
            collators.add(collator);
        }
        return collators;
    }

    /** The {@code jarsigner} executable of the JDK that runs the build (gradle/gradle-daemon-jvm.properties). */
    static String jarsigner() {
        return jarsigner(Path.of(System.getProperty("java.home"), "bin"));
    }

    /** Detects {@code jarsigner} or {@code jarsigner.exe} in the given JDK {@code bin} directory without checking OS names. */
    static String jarsigner(Path bin) {
        for (String name : List.of("jarsigner", "jarsigner.exe")) {
            Path candidate = bin.resolve(name).toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) {
                return candidate.toString();
            }
        }
        throw new IllegalStateException("no jarsigner program found in " + bin.toAbsolutePath().normalize());
    }

    private static void require(String value, String name, List<String> missing) {
        if (value.isBlank()) {
            missing.add(name);
        }
    }
}
