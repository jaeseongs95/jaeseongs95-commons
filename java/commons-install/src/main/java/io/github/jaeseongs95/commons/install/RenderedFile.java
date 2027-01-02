// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * One file of a deployment as text.
 *
 * @param path where the file belongs, absolute and with {@code /} (for example {@code /etc/systemd/system/x.service}); the writer puts it below its root
 * @param content the whole text: line ends are {@code \n}, and it ends with one
 * @param encoding how the program that reads the file decodes it
 */
public record RenderedFile(String path, String content, Charset encoding) {

    /**
     * Checks that no part is missing.
     *
     * @throws NullPointerException when a part is {@code null}
     */
    public RenderedFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(encoding, "encoding");
    }

    /**
     * A file that is read as UTF-8, as settings and service definitions are.
     *
     * @param path where the file belongs
     * @param content the whole text
     */
    public RenderedFile(String path, String content) {
        this(path, content, StandardCharsets.UTF_8);
    }
}
