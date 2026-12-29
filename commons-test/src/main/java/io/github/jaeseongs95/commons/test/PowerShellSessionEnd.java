// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/** Ends the PowerShell that the tests of this JVM shared ({@link PowerShellSession#shared()}) when the test run closes. JUnit finds this class through its service file. */
public final class PowerShellSessionEnd implements LauncherSessionListener {
    @Override
    public void launcherSessionClosed(LauncherSession session) {
        PowerShellSession.endShared();
    }
}
