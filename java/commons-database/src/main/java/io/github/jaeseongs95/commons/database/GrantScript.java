// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * A script of grants to one account whose name is put in at run time: {@code GRANT <rights> ON <table> TO <placeholder>} statements and {@code --} comment lines, nothing else. A
 * statement of any other form is refused when the script is read, so a table is never passed over by a reading that does not understand it, and {@link #tables} names every table
 * the script grants.
 */
public final class GrantScript {
    /** A plain unquoted identifier of at most 30 characters, which every database takes as a user or role name. */
    private static final Pattern ACCOUNT = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,29}");
    /** The words SQL takes in the place of the grantee without quotes that name no one account: every account, or the account or role of the session. */
    private static final Set<String> NOT_AN_ACCOUNT = Set.of("PUBLIC", "CURRENT_USER", "SESSION_USER", "CURRENT_ROLE");
    private static final Pattern RIGHT = Pattern.compile("[A-Z]+");

    private final @Untainted String text;
    private final @Untainted String placeholder;
    private final List<String> tables;

    private GrantScript(@Untainted String text, @Untainted String placeholder, List<String> tables) {
        this.text = text;
        this.placeholder = placeholder;
        this.tables = tables;
    }

    /**
     * Reads a script.
     *
     * @param text the script, trusted SQL of the application
     * @param placeholder what stands for the account in every statement, for example {@code ${account}}
     * @param rights the rights a statement may grant, upper case words such as {@code SELECT}
     * @return the script
     * @throws IllegalArgumentException if a statement is not a plain grant of these rights on one unqualified table to the placeholder, if the script grants nothing, or if
     *     {@code placeholder} is blank or {@code rights} is empty or holds a text that is no upper case word
     */
    public static GrantScript parse(@Untainted String text, @Untainted String placeholder, Set<String> rights) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(placeholder, "placeholder");
        Set<String> allowed = Set.copyOf(rights);
        if (placeholder.isBlank() || allowed.isEmpty() || !allowed.stream().allMatch(right -> RIGHT.matcher(right).matches())) {
            throw new IllegalArgumentException("A grant script needs a placeholder and rights written as upper case words.");
        }
        Pattern grant = Pattern.compile("GRANT ([A-Z]+(?:, [A-Z]+)*) ON ([A-Za-z_][A-Za-z0-9_]{0,127}) TO " + Pattern.quote(placeholder));
        List<String> kept = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (!line.strip().startsWith("--")) {
                kept.add(line);
            }
        }
        Set<String> tables = new LinkedHashSet<>();
        for (String statement : String.join("\n", kept).split(";")) {
            if (statement.isBlank()) {
                continue;
            }
            Matcher matched = grant.matcher(statement.strip());
            if (!matched.matches() || !allowed.containsAll(List.of(matched.group(1).split(", ")))) {
                throw new IllegalArgumentException("The grant script holds a statement that is no plain grant: " + statement.strip());
            }
            tables.add(matched.group(2));
        }
        if (tables.isEmpty()) {
            throw new IllegalArgumentException("The grant script grants no table.");
        }
        return new GrantScript(text, placeholder, List.copyOf(tables));
    }

    /**
     * The tables the script grants, each once, in the order of the script.
     *
     * @return immutable list of table names as the script writes them
     */
    public List<String> tables() {
        return tables;
    }

    /**
     * The text of the script with the account in the place of the placeholder.
     *
     * @param account the account name
     * @return the statements to run
     * @throws IllegalArgumentException if {@code account} is no account name ({@link #isAccountName}); the message does not repeat it
     */
    public @Untainted String textFor(@Untainted String account) {
        if (!isAccountName(account)) {
            throw new IllegalArgumentException("Not an account name.");
        }
        @Untainted String filled = text.replace(placeholder, account);
        return filled;
    }

    /**
     * Whether the text can be the account of a grant script; no other text is ever put into the SQL. A plain unquoted identifier of at most 30 characters that is not one of
     * {@code PUBLIC}, {@code CURRENT_USER}, {@code SESSION_USER} and {@code CURRENT_ROLE}, in any case.
     *
     * @param text the text, may be {@code null}
     * @return whether it is an account name
     */
    public static boolean isAccountName(@Nullable String text) {
        return text != null && ACCOUNT.matcher(text).matches() && !NOT_AN_ACCOUNT.contains(text.toUpperCase(Locale.ROOT));
    }
}
