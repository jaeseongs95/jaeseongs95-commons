// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
        requireNoLeadingDash(settings.name("sign.keystore"), keystore);
        requireNoLeadingDash(settings.name("sign.alias"), alias);
        if (!storeType.isBlank()) {
            requireNoLeadingDash(settings.name("sign.storetype"), storeType);
        }
        if (!timestampAuthority.isBlank()) {
            requireNoLeadingDash(settings.name("sign.tsa"), timestampAuthority);
            String lowerTsa = timestampAuthority.toLowerCase(Locale.ROOT);
            if (!lowerTsa.startsWith("https://") && !lowerTsa.startsWith("http://")) {
                throw new GradleException(settings.name("sign.tsa") + " must start with https:// or http://, not '" + timestampAuthority + "'");
            }
        }
        Path keystorePath = Path.of(keystore).toAbsolutePath().normalize();
        Path unsigned = getUnsignedJar().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path folder = getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path signed = folder.resolve(unsigned.getFileName().toString()).toAbsolutePath().normalize();
        Path checksum = folder.resolve(unsigned.getFileName() + ".sha256");
        requireNoLeadingDash("keystore path", keystorePath.toString());
        requireNoLeadingDash("unsigned jar path", unsigned.toString());
        requireNoLeadingDash("signed jar path", signed.toString());
        try {
            Files.createDirectories(folder);
            // What an earlier run made is not left to be taken for the result of this one.
            Files.deleteIfExists(signed);
            Files.deleteIfExists(checksum);
            List<String> command = new ArrayList<>(List.of(jarsigner(), "-keystore", keystorePath.toString(),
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
                spec.environment(storePasswordVariable, storePassword);
                spec.environment(keyPasswordVariable, keyPassword.isEmpty() ? storePassword : keyPassword);
            });
            Files.writeString(checksum, SignedJars.sha256(signed) + "  " + signed.getFileName() + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Rejects control, format, or ignorable Unicode characters (which JDK {@code jarsigner}'s {@code Collator.PRIMARY} option matcher ignores, allowing {@code \u0001-conf} to match
     * {@code -conf}) and rejects values whose leading graphic character is a dash.
     */
    static void requireNoLeadingDash(String name, String value) {
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            if (Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT || Character.isIdentifierIgnorable(codePoint)) {
                throw new GradleException(name + " must not contain control, format, or ignorable characters");
            }
            index += Character.charCount(codePoint);
        }
        String stripped = value.stripLeading();
        if (!stripped.isEmpty()) {
            int first = stripped.codePointAt(0);
            if (first == '-' || Character.getType(first) == Character.DASH_PUNCTUATION) {
                throw new GradleException(name + " must not start with '-': '" + value + "'");
            }
        }
    }

    /** The jarsigner of the JDK that runs the build (gradle/gradle-daemon-jvm.properties). */
    static String jarsigner() {
        return Path.of(System.getProperty("java.home"), "bin", "jarsigner").toAbsolutePath().normalize().toString();
    }

    private static void require(String value, String name, List<String> missing) {
        if (value.isBlank()) {
            missing.add(name);
        }
    }
}
