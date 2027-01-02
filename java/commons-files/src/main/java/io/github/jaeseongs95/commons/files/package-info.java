// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

/**
 * File handling that behaves the same on every operating system: atomic publication of whole files, files and folders private to their owner ({@code AccessPolicy},
 * {@code PathProtection}), checks and removal that follow no link, permission bits, portable paths, the case and Unicode normalization rules of a folder, file locks and sorted walks.
 * Where systems differ, the file system is asked; the name of the operating system is never read.
 */
@NullMarked
package io.github.jaeseongs95.commons.files;

import org.jspecify.annotations.NullMarked;
