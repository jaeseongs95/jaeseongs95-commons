// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * The start of a program when its user signs in: the entry with the scheduler of the system (the task scheduler of Windows, the user units of systemd, launchd) and the files that
 * scheduler reads. Which scheduler is used is found by which of its programs is there. The names, labels, descriptions and commands of an entry are the caller's.
 */
@NullMarked
package io.github.jaeseongs95.commons.resident.autostart;

import org.jspecify.annotations.NullMarked;
