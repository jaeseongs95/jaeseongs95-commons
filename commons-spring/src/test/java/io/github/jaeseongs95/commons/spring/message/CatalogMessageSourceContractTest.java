// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.json.JsonMapper;

@NullMarked
class CatalogMessageSourceContractTest {
    private CatalogMessageSource source(String english, @Nullable String korean) {
        var resolver = new PathMatchingResourcePatternResolver() {
            @Override public Resource[] getResources(String location) {
                String value = location.contains("/en/") ? english : location.contains("/ko/") ? korean : null;
                return value == null ? new Resource[0] : new Resource[] {new ByteArrayResource(value.getBytes(StandardCharsets.UTF_8))};
            }
        };
        return new CatalogMessageSource(resolver, JsonMapper.builder().build(), "classpath*:locales", _ -> false);
    }

    private static void assertRefusesAnEntry(Map<String, String> patterns) {
        assertThrows(UnsupportedOperationException.class, () -> patterns.put("a.three", "value"));
    }

    @Test void patternsMergeTranslationsAndRemainImmutable() {
        var source = source("{\"a.one\":\"English\",\"a.two\":\"Fallback\",\"b.one\":\"Ignored\"}", "{\"a.one\":\"Korean\"}");
        var patterns = source.patterns(Locale.KOREAN, "a.");
        assertEquals(Map.of("a.one", "Korean", "a.two", "Fallback"), patterns);
        assertRefusesAnEntry(patterns);
        assertEquals("Fallback", source.getMessage("a.two", null, Locale.KOREAN));
        assertEquals("English", source.getMessage("a.one", null, Locale.FRENCH));
    }

    @Test void resolvableTriesCodesInOrderThenDefaultOrThrows() {
        var source = source("{\"present\":\"Hello {0}\"}", null);
        var found = new DefaultMessageSourceResolvable(new String[] {"missing", "present"}, new Object[] {"Ada"}, "fallback");
        assertEquals("Hello Ada", source.getMessage(found, Locale.ENGLISH));
        assertEquals("fallback", source.getMessage(new DefaultMessageSourceResolvable(new String[] {"missing"}, null, "fallback"), Locale.ENGLISH));
        assertThrows(NoSuchMessageException.class, () -> source.getMessage(new DefaultMessageSourceResolvable(new String[] {"missing"}), Locale.ENGLISH));
    }

    @Test void invalidWordingConfigurationsFailAtFirstUse() {
        for (String catalog : new String[] {
                "{\"greeting#name=other\":\"friend\"}",
                "{\"greeting\":\"Hello {name}\",\"greeting#name=known\":\"friend\"}",
                "{\"greeting\":\"Hello {name}\",\"greeting#wrong=other\":\"friend\"}",
                "{\"greeting\":\"Hello\",\"greeting#=other\":\"friend\"}",
                "{\"greeting\":\"Hello {name,date}\"}"}) {
            var source = source(catalog, null);
            assertThrows(IllegalStateException.class, () -> source.getMessage("greeting", null, Locale.ENGLISH), catalog);
        }
    }

    private enum Presence {
        ONLINE, MYSTERY
    }

    private String said(String catalog, String argument, @Nullable Object value) {
        Map<String, @Nullable Object> arguments = new HashMap<>();
        arguments.put(argument, value);
        return source(catalog, null).getMessage("said", new Object[] {arguments}, Locale.ENGLISH);
    }

    /** A clause that is there for some counts only is a choice by the number's digits; the number in it is written the way the language writes one. */
    @Test void aChoiceByACountIsMadeByItsDigits() {
        String catalog = "{\"said\":\"changed{earlier}.\",\"said#earlier=0\":\"\",\"said#earlier=1\":\" (one before)\",\"said#earlier=other\":\" ({earlier,number} before)\"}";
        assertEquals("changed.", said(catalog, "earlier", 0));
        assertEquals("changed (one before).", said(catalog, "earlier", 1));
        assertEquals("changed (one before).", said(catalog, "earlier", 1L));
        assertEquals("changed (one before).", said(catalog, "earlier", 1.0), "one, however the number is held");
        assertEquals("changed (one before).", said(catalog, "earlier", 1.0f));
        assertEquals("changed (one before).", said(catalog, "earlier", new BigDecimal("1.00")));
        assertEquals("changed.", said(catalog, "earlier", new BigDecimal("0.00")));
        assertEquals("changed.", said(catalog, "earlier", -0.0));
        assertEquals("changed.", said(catalog, "earlier", -0.0f));
        assertEquals("changed (2 before).", said(catalog, "earlier", 2));
        assertEquals("changed (1,234 before).", said(catalog, "earlier", 1234));
    }

    @Test void nonFiniteFloatsAndDoublesSelectOtherWithoutThrowing() {
        String catalog = "{\"said\":\"{n}\",\"said#n=0\":\"zero\",\"said#n=other\":\"other\"}";
        assertEquals("other", said(catalog, "n", Double.NaN));
        assertEquals("other", said(catalog, "n", Double.POSITIVE_INFINITY));
        assertEquals("other", said(catalog, "n", Double.NEGATIVE_INFINITY));
        assertEquals("other", said(catalog, "n", Float.NaN));
        assertEquals("other", said(catalog, "n", Float.POSITIVE_INFINITY));
        assertEquals("other", said(catalog, "n", Float.NEGATIVE_INFINITY));
    }

    @Test void aChoiceIsMadeByTheValueAndIsOtherForTheRest() {
        String catalog = "{\"said\":\"{state}\",\"said#state=saved\":\"kept\",\"said#state=ONLINE\":\"here\",\"said#state=other\":\"none\"}";
        assertEquals("kept", said(catalog, "state", "saved"));
        assertEquals("here", said(catalog, "state", Presence.ONLINE), "an enum constant picks by its name");
        assertEquals("none", said(catalog, "state", Presence.MYSTERY));
        assertEquals("none", said(catalog, "state", "unheard-of"));
        assertEquals("none", said(catalog, "state", null));
    }

    @Test void anArgumentThatIsNotGivenIsWrittenAsItsNameAndANumberThatIsNotGivenIsAnError() {
        var source = source("{\"text\":\"Hello {name}\",\"number\":\"{count,number} files\"}", null);
        assertEquals("Hello {name}", source.getMessage("text", new Object[] {Map.of()}, Locale.ENGLISH));
        assertThrows(IllegalArgumentException.class, () -> source.getMessage("number", new Object[] {Map.of()}, Locale.ENGLISH));
        Map<String, @Nullable Object> nullCount = new HashMap<>();
        nullCount.put("count", null);
        assertThrows(IllegalArgumentException.class, () -> source.getMessage("number", new Object[] {nullCount}, Locale.ENGLISH));
    }

    @Test void aQuotedBraceIsABraceAndADoubledApostropheIsOne() {
        assertEquals("it's {x} 7", source("{\"said\":\"it''s '{x}' {n}\"}", null).getMessage("said", new Object[] {Map.of("n", 7)}, Locale.ENGLISH));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{n, plural, one {a} other {b}}", "{n,date}", "{n", "it's {n}"})
    void aFormOtherThanANameAndANumberIsRefused(String pattern) {
        assertThrows(IllegalArgumentException.class, () -> CatalogPattern.parse(pattern));
    }

    @Test void aKeyNobodyHasIsMissingOrTheDefaultMessage() {
        var source = source("{\"present\":\"x\"}", "{}");
        assertThrows(NoSuchMessageException.class, () -> source.getMessage("no.such.key", null, Locale.KOREAN));
        assertEquals("fallback", source.getMessage("no.such.key", null, "fallback", Locale.KOREAN));
    }
}
