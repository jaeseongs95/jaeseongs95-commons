// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

/**
 * File handling that behaves the same on every operating system: atomic publication of whole files, files and folders private to their owner ({@code AccessPolicy},
 * {@code PathProtection}), checks and removal that follow no link, permission bits, portable paths and globs, the case and Unicode normalization rules of a folder, file locks,
 * sorted walks, checksum lists of released files, the quarantine of stored files that no row uses ({@code Reconciler}), the version in the manifest of a JAR, paths that need no quoting and the placing of the files that a report names.
 * Where systems differ, the file system is asked; the name of the operating system is never read.
 */
@NullMarked
package io.github.jaeseongs95.commons.files;

import org.jspecify.annotations.NullMarked;
