// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.nio.file.Path;

/**
 * A driver jar and the digest it must have.
 *
 * @param jar the absolute, normalized path of the jar
 * @param sha256 the SHA-256 of the jar in hexadecimal
 */
public record PinnedJar(Path jar, String sha256) {
}
