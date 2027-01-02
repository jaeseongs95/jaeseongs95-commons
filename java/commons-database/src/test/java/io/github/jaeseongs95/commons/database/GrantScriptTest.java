// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class GrantScriptTest {
    private static final String PLACEHOLDER = "${account}";
    private static final Set<String> RIGHTS = Set.of("SELECT", "INSERT", "UPDATE", "DELETE", "MAINTAIN");

    private static GrantScript parse(@Untainted String text) {
        return GrantScript.parse(text, PLACEHOLDER, RIGHTS);
    }

    // TODO-CASE a grant script names each granted table once in its order and puts the account in the place of the placeholder
    @Test
    void theTablesAreThoseOfTheStatements() {
        GrantScript script = parse("""
                -- a comment; with a semicolon and ${account}
                GRANT SELECT ON b_table TO ${account};
                GRANT SELECT, INSERT ON a_table TO ${account};

                GRANT MAINTAIN ON b_table TO ${account};
                """);

        assertEquals(List.of("b_table", "a_table"), script.tables());
        assertThrows(UnsupportedOperationException.class, () -> script.tables().add("c"));
        assertTrue(script.textFor("app_account").contains("GRANT SELECT ON b_table TO app_account;"));
        assertFalse(script.textFor("app_account").contains(PLACEHOLDER));
    }

    // TODO-CASE a statement that is no plain grant of the allowed rights to the placeholder, and a script that grants nothing, are refused
    @ParameterizedTest
    @ValueSource(strings = {
        "GRANT SELECT ON a_table TO ${account};\nCREATE TABLE b_table (id INT);",
        "GRANT SELECT ON a_table TO someone;",
        "GRANT ALL ON a_table TO ${account};",
        "GRANT TRUNCATE ON a_table TO ${account};",
        "GRANT SELECT, REFERENCES ON a_table TO ${account};",
        "GRANT SELECT ON ledger.a_table TO ${account};",
        "GRANT SELECT ON a_table TO ${account} WITH GRANT OPTION;",
        "-- only a comment\n",
        ""
    })
    void aStatementThatIsNoPlainGrantIsRefused(@Untainted String text) {
        assertThrows(IllegalArgumentException.class, () -> GrantScript.parse(text, PLACEHOLDER, RIGHTS));
    }

    // TODO-CASE a grant script needs a placeholder and upper case rights
    @Test
    void aReaderNeedsAPlaceholderAndRights() {
        assertThrows(IllegalArgumentException.class, () -> GrantScript.parse("GRANT SELECT ON a TO x;", " ", RIGHTS));
        assertThrows(IllegalArgumentException.class, () -> GrantScript.parse("GRANT SELECT ON a TO x;", "x", Set.of()));
        assertThrows(IllegalArgumentException.class, () -> GrantScript.parse("GRANT SELECT ON a TO x;", "x", Set.of("select")));
    }

    // TODO-CASE a plain identifier of at most 30 characters is an account name
    @ParameterizedTest
    @ValueSource(strings = {"a", "APP_ACCOUNT", "ledger_app", "A1_b2", "abcdefghijklmnopqrstuvwxyz0123", "publicity", "public_app", "current_users", "my_public",
            "session_user_x"})
    void aPlainIdentifierIsAnAccountName(String name) {
        assertTrue(GrantScript.isAccountName(name));
    }

    // TODO-CASE a text that is no plain identifier, or a word for a group of accounts, is no account name and no statement is made for it
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"a'b", "a b", "a;b", "a-b", "a.b", "1abc", "a\"b", "a\nb", "ünicode", "abcdefghijklmnopqrstuvwxyz01234", "public", "PUBLIC", "Public",
            "current_user", "CURRENT_USER", "Session_User", "session_user", "current_role", "CURRENT_ROLE"})
    void anythingElseIsNoAccountName(@Nullable @Untainted String name) {
        assertFalse(GrantScript.isAccountName(name));
        if (name != null) {
            GrantScript script = parse("GRANT SELECT ON a_table TO ${account};");
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> script.textFor(name));
            assertFalse(!name.isEmpty() && refused.getMessage().contains(name), "the text is not repeated");
        }
    }
}
