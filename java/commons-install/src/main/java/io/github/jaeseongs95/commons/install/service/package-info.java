// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * The services of a computer: asking, stopping and starting them with systemd or with the service control of Windows, keeping them from starting while their files change, and
 * the definitions that register them (a systemd unit, a WinSW configuration, a task of the Windows Task Scheduler). The tools are run by their full path with argument lists,
 * never through a shell. The names, descriptions, header comments, arguments and time limits are the caller's.
 */
@NullMarked
package io.github.jaeseongs95.commons.install.service;

import org.jspecify.annotations.NullMarked;
