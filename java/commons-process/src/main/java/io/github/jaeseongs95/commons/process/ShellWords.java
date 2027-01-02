// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.util.Objects;
import java.util.regex.Pattern;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * One word of a command line that a shell reads, written so that the shell takes it as it is. This is for a line that is stored for a shell to run (a configuration of a host, a
 * wrapper script); a program that this process starts itself gets its arguments as a list ({@link ToolProcess.Command}) and needs no quoting. No word holds a NUL character or
 * a line break.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ShellWords {
    private static final Pattern POSIX_SAFE_WORD = Pattern.compile("^[A-Za-z0-9_@%+=:,./-]+$");
    /**
     * PowerShell ends a single-quoted literal at each of these characters; a doubled one stands for itself. Beside the apostrophe they are the typographic single quotes
     * U+2018 to U+201B.
     */
    private static final Pattern POWERSHELL_QUOTE = Pattern.compile("['\\x{2018}-\\x{201B}]");

    /**
     * A word for a POSIX shell: as it is when it holds only characters the shell takes literally, in single quotes otherwise.
     *
     * @param word the word
     * @return the text for the command line
     * @throws NullPointerException when {@code word} is null
     * @throws IllegalArgumentException when {@code word} holds a NUL character or a line break
     */
    public static String posix(String word) {
        requireOneLine(word);
        if (POSIX_SAFE_WORD.matcher(word).matches()) {
            return word;
        }
        return "'" + word.replace("'", "'\\''") + "'";
    }

    /**
     * A single-quoted literal of PowerShell; each of the five characters that end one is doubled.
     *
     * @param word the word
     * @return the text for the command line
     * @throws NullPointerException when {@code word} is null
     * @throws IllegalArgumentException when {@code word} holds a NUL character or a line break
     */
    public static String powerShell(String word) {
        requireOneLine(word);
        return "'" + POWERSHELL_QUOTE.matcher(word).replaceAll("$0$0") + "'";
    }

    /**
     * A word in double quotes for {@code cmd.exe}. It expands {@code %NAME%} inside quotes too, and {@code !NAME!} where delayed expansion is on, and has no way to write these
     * signs or a quote that holds in both, so such a word is refused. Backslashes are left as they are: a program that splits its command line by the rules of
     * {@code CommandLineToArgvW} reads one before the closing quote as escaping it, so a caller whose word may end in one writes the path with forward slashes.
     *
     * @param word the word
     * @return the text for the command line
     * @throws NullPointerException when {@code word} is null
     * @throws IllegalArgumentException when {@code word} holds {@code %}, {@code !}, a quote, a NUL character or a line break
     */
    public static String cmd(String word) {
        requireOneLine(word);
        if (word.indexOf('%') >= 0 || word.indexOf('!') >= 0 || word.indexOf('"') >= 0) {
            throw new IllegalArgumentException("cmd.exe cannot take a word with a percent sign, an exclamation mark or a quote: " + word);
        }
        return "\"" + word + "\"";
    }

    private static void requireOneLine(String word) {
        Objects.requireNonNull(word, "word");
        if (word.indexOf('\0') >= 0 || word.indexOf('\r') >= 0 || word.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("A word of a command line holds no NUL character and no line break.");
        }
    }
}
