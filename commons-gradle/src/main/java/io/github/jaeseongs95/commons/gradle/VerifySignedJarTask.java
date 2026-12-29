// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.nio.file.Path;
import java.util.Locale;
import javax.inject.Inject;
import org.gradle.work.DisableCachingByDefault;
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

/**
 * Checks an existing signed jar, without any secret: {@code jarsigner -verify}, every entry signed by one certificate, the content of the unsigned jar, and, when its fingerprint is
 * given, that the certificate is the one expected. It makes nothing anew, so a damaged file is found and not replaced.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class VerifySignedJarTask extends DefaultTask {
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getSignedJar();

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getUnsignedJar();

    /** The SHA-256 of the release certificate, as hex with or without colons (what {@code keytool -list -v} prints). */
    @Internal
    public abstract Property<String> getExpectedCertificateSha256();

    @Inject
    protected abstract ExecOperations getExecOperations();

    @Inject
    protected abstract ProviderFactory getProviders();

    @TaskAction
    public void verify() {
        Path signed = getSignedJar().get().getAsFile().toPath();
        getExecOperations().exec(spec -> spec.commandLine(SignJarTask.jarsigner(), "-verify", signed.toString()));
        SignedJars.Signature signature = SignedJars.signature(signed);
        SignedJars.requireSameContent(getUnsignedJar().get().getAsFile().toPath(), signed);
        String expected = expectedCertificate(getExpectedCertificateSha256(), getProviders());
        if (!expected.isEmpty() && !expected.equals(signature.certificateSha256())) {
            throw new GradleException(signed.getFileName() + " is signed with another certificate than the expected one: " + signature.certificateSha256());
        }
        getLogger().lifecycle("Signed by certificate SHA-256 {}{}{}", signature.certificateSha256(), signature.timestamped() ? ", timestamped" : ", not timestamped",
                !expected.isEmpty() ? "" : "; the signer was not compared with an expected certificate");
    }

    /** The expected fingerprint in the form {@link SignedJars.Signature} has; empty when none is given. */
    public static String expectedCertificate(Property<String> own, ProviderFactory providers) {
        ConsumerSettings settings = new ConsumerSettings(providers);
        return SignJarTask.setting(own, providers, settings.name("sign.certificateSha256"), settings.variable("SIGN_CERTIFICATE_SHA256")).replace(":", "").strip().toLowerCase(Locale.ROOT);
    }
}
