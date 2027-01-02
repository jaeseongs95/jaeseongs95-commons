// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Words that a program writes into arguments are read back as those words. */
@VeridgerKind("UNIT")
class PhraseCatalogTest {
    private static final PhraseCatalog PHRASES = new PhraseCatalog(List.of(
            new PhraseCatalog.Phrase("size", "size", Set.of("hash")),
            new PhraseCatalog.Phrase("size.declared", "size {0}, declared {1}", Set.of("hash")),
            new PhraseCatalog.Phrase("received", "received {0} of {1} bytes", Set.of("incomplete")),
            new PhraseCatalog.Phrase("open.items", "{0} has {1} open item(s)", Set.of("ready")),
            new PhraseCatalog.Phrase("both", "{0}; also {1}", Set.of("ready")),
            new PhraseCatalog.Phrase("any", "{0}", Set.of("ready"))), "both");

    // TODO-CASE a phrase puts every value in its own place once, so a value that looks like a place stays as given
    @Test
    void aValueThatLooksLikeAPlaceStaysAsItIs() {
        assertEquals("received 7 of {0} bytes", PHRASES.text("received", "7", "{0}"));
        assertEquals("received {1} of 9 bytes", PHRASES.text("received", "{1}", "9"));
        assertEquals("received $1 of \\ bytes", PHRASES.text("received", "$1", "\\"));
        assertEquals("received 7 of {1} bytes", PHRASES.text("received", "7"));
        assertThrows(IllegalArgumentException.class, () -> PHRASES.text("unknown"));
    }

    // TODO-CASE an argument is read back as the closest phrase of its scope, the joining one before the others
    @Test
    void theClosestPhraseIsRead() {
        assertEquals(Optional.of(new PhraseCatalog.Match("size", List.of())), PHRASES.match("hash", "size"));
        assertEquals(Optional.of(new PhraseCatalog.Match("size.declared", List.of("1", "2"))), PHRASES.match("hash", "size 1, declared 2"));
        assertEquals(Optional.of(new PhraseCatalog.Match("both", List.of("A has 1 open item(s)", "x"))), PHRASES.match("ready", "A has 1 open item(s); also x"));
        assertEquals(Optional.of(new PhraseCatalog.Match("open.items", List.of("A\nB", "1"))), PHRASES.match("ready", "A\nB has 1 open item(s)"));
        assertEquals(Optional.of(new PhraseCatalog.Match("any", List.of("other"))), PHRASES.match("ready", "other"));
        assertEquals(Optional.empty(), PHRASES.match("incomplete", "size"));
        assertEquals(Optional.empty(), PHRASES.match("other", "size"));
    }

    // TODO-CASE a catalog refuses two phrases of one key, places out of order and a joining key without a phrase
    @Test
    void aWrongCatalogIsRefused() {
        PhraseCatalog.Phrase phrase = new PhraseCatalog.Phrase("k", "word", Set.of());
        assertThrows(IllegalArgumentException.class, () -> new PhraseCatalog(List.of(phrase, phrase), null));
        assertThrows(IllegalArgumentException.class, () -> new PhraseCatalog(List.of(phrase), "both"));
        assertThrows(IllegalArgumentException.class, () -> new PhraseCatalog.Phrase("k", "{1} and {0}", Set.of()));
    }
}
