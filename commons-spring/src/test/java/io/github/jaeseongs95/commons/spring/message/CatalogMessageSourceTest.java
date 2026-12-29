// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.springframework.context.NoSuchMessageException;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import tools.jackson.databind.json.JsonMapper;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Where the source looks its catalogs up, the language it answers in when it has none, and the keys it leaves out. */
@NullMarked
@VeridgerKind("SEC")
class CatalogMessageSourceTest {
    /** A source whose only catalog is this English one, at the location {@code classpath*:texts}. */
    private static CatalogMessageSource source(String english) {
        ResourcePatternResolver resources = new PathMatchingResourcePatternResolver() {
            @Override
            public Resource[] getResources(String locationPattern) {
                return locationPattern.equals("classpath*:texts/en/*.json")
                        ? new Resource[] {new ByteArrayResource(english.getBytes(StandardCharsets.UTF_8))} : new Resource[0];
            }
        };
        return new CatalogMessageSource(resources, JsonMapper.builder().build(), "classpath*:texts", key -> key.endsWith(".descriptionSha256"));
    }

    @Test
    void aLanguageWithNoCatalogIsAnsweredInEnglish() {
        CatalogMessageSource source = source("{\"greeting\":\"{count,number} files\"}");
        Object[] arguments = {Map.of("count", 1234)};
        for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.FRENCH, Locale.ROOT}) {
            assertEquals("1,234 files", source.getMessage("greeting", arguments, locale));
        }
        assertEquals("1,234 files", source.getMessage("greeting", arguments, "fallback", null));
    }

    @Test
    void descriptionFingerprintMetadataKeysAreExcludedFromRuntimeLookupAndPatterns() {
        CatalogMessageSource isolated = source("""
                {
                  "tools.demo.description": "Demo tool.",
                  "tools.demo.descriptionSha256": "%s"
                }
                """.formatted("a".repeat(64)));
        assertEquals("Demo tool.", isolated.getMessage("tools.demo.description", new Object[0], Locale.ENGLISH));
        assertThrows(NoSuchMessageException.class, () -> isolated.getMessage("tools.demo.descriptionSha256", new Object[0], Locale.ENGLISH));
        assertEquals(Map.of("tools.demo.description", "Demo tool."), isolated.patterns(Locale.ENGLISH, "tools."));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0012")
    void rejectsNullConstructorArgsAndBlocksUntrustedLocalesAndEmptyCacheGrowth() {
        JsonMapper mapper = JsonMapper.builder().build();
        PathMatchingResourcePatternResolver defaultResolver = new PathMatchingResourcePatternResolver();
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(null, mapper, "classpath*:texts", _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, null, "classpath*:texts", _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, mapper, null, _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, mapper, "classpath*:texts", null));

        List<String> requestedPatterns = new ArrayList<>();
        ResourcePatternResolver tracking = new PathMatchingResourcePatternResolver() {
            @Override
            public Resource[] getResources(String locationPattern) {
                requestedPatterns.add(locationPattern);
                return locationPattern.equals("classpath*:texts/en/*.json")
                        ? new Resource[] {new ByteArrayResource("{\"greeting\":\"Hello\"}".getBytes(StandardCharsets.UTF_8))} : new Resource[0];
            }
        };
        CatalogMessageSource source = new CatalogMessageSource(tracking, mapper, "classpath*:texts", _ -> false);

        for (String badTag : List.of("..", "../en", "*", "**", "en/*", "12", "a", "abcdefghi")) {
            Locale untrusted = Locale.of(badTag);
            assertEquals("Hello", source.getMessage("greeting", null, untrusted));
            assertEquals(Map.of("greeting", "Hello"), source.patterns(untrusted, ""));
        }
        assertTrue(requestedPatterns.stream().allMatch("classpath*:texts/en/*.json"::equals),
                "invalid locale tags must never reach the resource resolver: " + requestedPatterns);

        // Missing valid locales resolve once per call (not twice) and are not cached in memory
        requestedPatterns.clear();
        assertEquals("Hello", source.getMessage("greeting", null, Locale.FRENCH));
        assertEquals(List.of("classpath*:texts/fr/*.json"), requestedPatterns);

        // Repeating the missing locale probes again because empty catalogs are not cached
        requestedPatterns.clear();
        assertEquals("Hello", source.getMessage("greeting", null, Locale.FRENCH));
        assertEquals(List.of("classpath*:texts/fr/*.json"), requestedPatterns);
    }
}
