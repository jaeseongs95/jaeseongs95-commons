// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

/** The scheduler that starts a program at the sign-in of a user. */
public enum SchedulerKind {
    /** The task scheduler of Windows ({@code schtasks.exe}). */
    SCHTASKS,
    /** The user units of systemd ({@code systemctl --user}). */
    SYSTEMD_USER,
    /** The launch agents of launchd ({@code launchctl}). */
    LAUNCHD,
    /** The system has none of them. */
    NONE
}
