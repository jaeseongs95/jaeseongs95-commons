// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

/**
 * Checks an existing signed jar, without any secret: copies it once to a private temporary snapshot and runs {@code jarsigner -verify}, single-signer entry verification, and
 * byte-for-byte comparison against the unsigned jar on that snapshot, and, when its fingerprint is given, verifies that the certificate is the one expected. It makes nothing anew,
 * so a damaged file is found and not replaced.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class VerifySignedJarTask extends DefaultTask {
    /** Creates the task; instantiated by Gradle. */
    public VerifySignedJarTask() {
    }

    /**
     * The signed JAR file to verify.
     *
     * @return property holding the signed JAR file
     */
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getSignedJar();

    /**
     * The reproducible unsigned JAR whose entries and manifest attributes must match the signed JAR.
     *
     * @return property holding the unsigned reference JAR file
     */
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getUnsignedJar();

    /**
     * The SHA-256 of the release certificate, as hex with or without colons (what {@code keytool -list -v} prints).
     *
     * @return property holding the expected certificate SHA-256 fingerprint
     */
    @Internal
    public abstract Property<String> getExpectedCertificateSha256();

    /**
     * Gradle process execution service used to invoke {@code jarsigner -verify}.
     *
     * @return injected process execution service
     */
    @Inject
    protected abstract ExecOperations getExecOperations();

    /**
     * Gradle provider factory used to read the optional expected certificate fingerprint lazily.
     *
     * @return injected Gradle provider factory
     */
    @Inject
    protected abstract ProviderFactory getProviders();

    /** Verifies the signed JAR against {@code jarsigner -verify}, the unsigned JAR, and the optional expected certificate fingerprint. */
    @TaskAction
    public void verify() {
        Path signed = getSignedJar().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path unsigned = getUnsignedJar().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path snapshot = null;
        Throwable failure = null;
        try {
            snapshot = Files.createTempFile("verify-signed-", ".jar").toAbsolutePath().normalize();
            SignJarTask.requireSafeFilePath("verification snapshot path", snapshot.toString());
            Files.copy(signed, snapshot, StandardCopyOption.REPLACE_EXISTING);
            Path verifyTarget = snapshot;
            getExecOperations().exec(spec -> {
                spec.commandLine(SignJarTask.jarsigner(),
                        "-J-Duser.language=en", "-J-Duser.country=US", "-J-Duser.script=", "-J-Duser.variant=",
                        "-verify", verifyTarget.toString());
                SignJarTask.clearConflictingJvmEnvironment(spec);
            });
            SignedJars.Signature signature = SignedJars.verifySameContent(unsigned, snapshot);
            String expected = expectedCertificate(getExpectedCertificateSha256(), getProviders());
            if (!expected.isEmpty() && !expected.equals(signature.certificateSha256())) {
                throw new GradleException(signed.getFileName() + " is signed with another certificate than the expected one: " + signature.certificateSha256());
            }
            getLogger().lifecycle("Signed by certificate SHA-256 {}{}{}", signature.certificateSha256(), signature.timestamped() ? ", timestamped" : ", not timestamped",
                    !expected.isEmpty() ? "" : "; the signer was not compared with an expected certificate");
        } catch (IOException e) {
            UncheckedIOException wrapped = new UncheckedIOException("cannot copy signed jar " + signed + " for verification", e);
            failure = wrapped;
            throw wrapped;
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            if (snapshot != null) {
                try {
                    Files.deleteIfExists(snapshot);
                } catch (IOException cleanup) {
                    if (failure != null) {
                        failure.addSuppressed(cleanup);
                    } else {
                        throw new UncheckedIOException("cannot delete temporary verification jar " + snapshot, cleanup);
                    }
                }
            }
        }
    }

    /**
     * Resolves the expected certificate SHA-256 fingerprint in lower-case hex without colons; returns an empty string when none is given.
     *
     * @param own task property override
     * @param providers Gradle provider factory
     * @return normalized expected certificate SHA-256 hex string, or empty if unset
     */
    public static String expectedCertificate(Property<String> own, ProviderFactory providers) {
        ConsumerSettings settings = new ConsumerSettings(providers);
        return SignJarTask.setting(own, providers, settings.name("sign.certificateSha256"), settings.variable("SIGN_CERTIFICATE_SHA256")).replace(":", "").strip().toLowerCase(Locale.ROOT);
    }
}
