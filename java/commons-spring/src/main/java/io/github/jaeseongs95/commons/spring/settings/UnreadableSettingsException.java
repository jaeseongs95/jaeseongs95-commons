// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.settings;

import java.io.IOException;
import java.io.Serial;

import org.springframework.core.io.Resource;

/**
 * A settings file that cannot be read: which file, where and why. It has no cause and takes no text from the file or from the
 * parser, because a line of a settings file can hold a secret and whatever is thrown ends up on a terminal or in a log.
 */
public final class UnreadableSettingsException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Why the file cannot be read. The parser words its problems with pieces of the file, so these words are ours. */
    public enum Problem {
        /** The file cannot be opened or read. */
        ACCESS,
        /** The text is not in the encoding it is read with. */
        ENCODING,
        /** The syntax of the file is not valid. */
        SYNTAX,
        /** A key is written twice. */
        DUPLICATE_KEY,
        /** An anchor or an alias is not valid. */
        ANCHOR,
        /** A value or a tag cannot be read. */
        VALUE
    }

    private final String file;
    private final int line;
    private final int startLine;
    private final Problem problem;

    private UnreadableSettingsException(String file, int line, int startLine, Problem problem) {
        this.file = file;
        this.line = line;
        this.startLine = startLine;
        this.problem = problem;
    }

    static UnreadableSettingsException of(Resource resource, Problem problem) {
        return of(resource, 0, 0, problem);
    }

    static UnreadableSettingsException of(Resource resource, int line, int startLine, Problem problem) {
        String file;
        try {
            file = resource.isFile() ? resource.getFile().getAbsolutePath() : resource.getDescription();
        } catch (IOException gone) {
            file = resource.getDescription();
        }
        return new UnreadableSettingsException(file, line, startLine, problem);
    }

    /**
     * The file.
     *
     * @return the absolute path of a file, or the description of a resource that is none
     */
    public String file() {
        return file;
    }

    /**
     * The line of the problem.
     *
     * @return the line, from 1; 0 when there is none to name
     */
    public int line() {
        return line;
    }

    /**
     * The line where the part that has the problem begins.
     *
     * @return the line, from 1; 0 when the parser does not say
     */
    public int startLine() {
        return startLine;
    }

    /**
     * Why the file cannot be read.
     *
     * @return the kind of the problem
     */
    public Problem problem() {
        return problem;
    }

    @Override
    public String getMessage() {
        return "Unreadable settings file " + file + (line == 0 ? "" : ", line " + line) + ": " + problem;
    }
}
