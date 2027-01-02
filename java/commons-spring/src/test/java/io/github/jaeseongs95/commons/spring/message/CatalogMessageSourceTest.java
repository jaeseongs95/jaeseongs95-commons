// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import tools.jackson.databind.json.JsonMapper;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Where the source looks its catalogs up, the language it answers in when it has none, and the keys it leaves out. */
@NullMarked
@VeridgerKind("SEC")
class CatalogMessageSourceTest {
    private static <T> T nullValue() {
        List<@Nullable T> slot = new java.util.ArrayList<>(1);
        slot.add(null);
        return slot.getFirst();
    }

    private static ResourcePatternResolver realCountingResolver(AtomicInteger resolverCalls, AtomicInteger emptyCatalogStreamOpens) {
        PathMatchingResourcePatternResolver delegate = new PathMatchingResourcePatternResolver();
        return new ResourcePatternResolver() {
            @Override
            public Resource[] getResources(String locationPattern) throws IOException {
                resolverCalls.incrementAndGet();
                Resource[] found = delegate.getResources(locationPattern);
                Resource[] wrapped = new Resource[found.length];
                for (int i = 0; i < found.length; i++) {
                    Resource target = found[i];
                    boolean isJa = target.getURL().getPath().contains("/ja/");
                    wrapped[i] = isJa ? new AbstractResource() {
                        @Override
                        public String getDescription() {
                            return target.getDescription();
                        }

                        @Override
                        public java.net.URL getURL() throws IOException {
                            return target.getURL();
                        }

                        @Override
                        public InputStream getInputStream() throws IOException {
                            emptyCatalogStreamOpens.incrementAndGet();
                            return target.getInputStream();
                        }
                    } : target;
                }
                return wrapped;
            }

            @Override
            public Resource getResource(String location) {
                return delegate.getResource(location);
            }

            @Override
            public @Nullable ClassLoader getClassLoader() {
                return delegate.getClassLoader();
            }
        };
    }

    /** A source whose only catalog is this English one, backed by a real {@link PathMatchingResourcePatternResolver}. */
    private static CatalogMessageSource source(Path root, String english) throws IOException {
        Path enDir = root.resolve("en");
        Files.createDirectories(enDir);
        Files.writeString(enDir.resolve("messages.json"), english, StandardCharsets.UTF_8);
        return new CatalogMessageSource(new PathMatchingResourcePatternResolver(), JsonMapper.builder().build(),
                root.toUri().toString(), key -> key.endsWith(".descriptionSha256"));
    }

    @Test
    void aLanguageWithNoCatalogIsAnsweredInEnglish(@TempDir Path root) throws IOException {
        CatalogMessageSource source = source(root, "{\"greeting\":\"{count,number} files\"}");
        Object[] arguments = {Map.of("count", 1234)};
        for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.FRENCH, Locale.ROOT}) {
            assertEquals("1,234 files", source.getMessage("greeting", arguments, locale));
        }
        assertEquals("1,234 files", source.getMessage("greeting", arguments, "fallback", null));
    }

    @Test
    void descriptionFingerprintMetadataKeysAreExcludedFromRuntimeLookupAndPatterns(@TempDir Path root) throws IOException {
        CatalogMessageSource isolated = source(root, """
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
    void rejectsNullConstructorArgsAndBlocksUntrustedLocalesAndRealResolverScanGrowth(@TempDir Path root) throws IOException {
        JsonMapper mapper = JsonMapper.builder().build();
        PathMatchingResourcePatternResolver defaultResolver = new PathMatchingResourcePatternResolver();
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(nullValue(), mapper, "classpath*:texts", _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, nullValue(), "classpath*:texts", _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, mapper, nullValue(), _ -> false));
        assertThrows(NullPointerException.class, () -> new CatalogMessageSource(defaultResolver, mapper, "classpath*:texts", nullValue()));

        Files.createDirectories(root.resolve("en"));
        Files.writeString(root.resolve("en/messages.json"), "{\"greeting\":\"Hello\"}", StandardCharsets.UTF_8);
        Files.createDirectories(root.resolve("ko"));
        Files.writeString(root.resolve("ko/messages.json"), "{\"greeting\":\"안녕하세요\"}", StandardCharsets.UTF_8);
        Files.createDirectories(root.resolve("ja"));
        Files.writeString(root.resolve("ja/messages.json"), "{}", StandardCharsets.UTF_8);

        AtomicInteger resolverCalls = new AtomicInteger();
        AtomicInteger emptyCatalogStreamOpens = new AtomicInteger();
        ResourcePatternResolver realCountingResolver = realCountingResolver(resolverCalls, emptyCatalogStreamOpens);
        CatalogMessageSource source = new CatalogMessageSource(realCountingResolver, mapper, root.toUri().toString(), _ -> false);

        assertEquals("안녕하세요", source.getMessage("greeting", null, Locale.KOREAN));
        assertEquals(1, resolverCalls.get(), "available catalogs must be discovered in a single pattern scan");

        // An existing empty catalog (ja) must be cached once instead of re-opening and re-parsing JSON on every request.
        for (int i = 0; i < 50; i++) {
            assertEquals("Hello", source.getMessage("greeting", null, Locale.JAPANESE));
            assertEquals(Map.of("greeting", "Hello"), source.patterns(Locale.JAPANESE, ""));
        }
        assertEquals(1, emptyCatalogStreamOpens.get(), "discovered empty catalog must be opened and parsed only once");

        for (String badTag : List.of("..", "../en", "*", "**", "en/*", "12", "a", "abcdefghi")) {
            Locale untrusted = Locale.of(badTag);
            assertEquals("Hello", source.getMessage("greeting", null, untrusted));
            assertEquals(Map.of("greeting", "Hello"), source.patterns(untrusted, ""));
        }

        // Hundreds of distinct syntactically-valid [a-z]{2,8} unknown locales must never trigger resolver scans or rootDirCache growth.
        for (int i = 0; i < 400; i++) {
            char first = (char) ('a' + (i / 26));
            char second = (char) ('a' + (i % 26));
            String tag = "zz" + first + second;
            assertEquals("Hello", source.getMessage("greeting", null, Locale.of(tag)));
        }
        assertEquals("Hello", source.getMessage("greeting", null, Locale.FRENCH));
        assertEquals(1, resolverCalls.get(), "unknown valid locales must never invoke getResources() again");
    }

    // TODO-CASE a catalog that is no object, has a value that is no string or has a key twice in one file is refused with the file and the key
    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            {"greeting":null}                  ; greeting
            {"greeting":{"nested":"x"}}        ; greeting
            {"greeting":["x"]}                 ; greeting
            {"greeting":1}                     ; greeting
            {"greeting":"a","greeting":"b"}    ; greeting
            ["greeting"]                       ; messages.json
            {"greeting":                       ; messages.json
            """)
    void aCatalogThatIsNotOneFlatObjectOfStringsIsRefused(String json, String named, @TempDir Path root) throws IOException {
        CatalogMessageSource source = source(root, json);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> source.getMessage("greeting", null, Locale.ENGLISH));

        assertTrue(refused.getMessage().contains("messages.json") && refused.getMessage().contains(named), refused.getMessage());
    }

    // TODO-CASE a key in two catalog files of one language is refused with a file and the key instead of the last one winning
    @Test
    void aKeyInTwoFilesOfOneLanguageIsRefused(@TempDir Path root) throws IOException {
        CatalogMessageSource source = source(root, "{\"greeting\":\"Hello\"}");
        Files.writeString(root.resolve("en/more.json"), "{\"greeting\":\"Hi\"}", StandardCharsets.UTF_8);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> source.getMessage("greeting", null, Locale.ENGLISH));

        assertTrue(refused.getMessage().contains(".json") && refused.getMessage().contains("greeting"), refused.getMessage());
    }

    @Nested
    @VeridgerKind("UNIT")
    class Bcp47AndDefaultLocale {
        @Test
        void supportsBcp47RegionAndScriptTagsWithFallbackChain(@TempDir Path root) throws IOException {
            writeCatalog(root, "en", "{\"a\":\"EN-A\",\"b\":\"EN-B\",\"c\":\"EN-C\"}");
            writeCatalog(root, "pt", "{\"a\":\"PT-A\",\"b\":\"PT-B\"}");
            writeCatalog(root, "pt-BR", "{\"a\":\"PT-BR-A\"}");
            writeCatalog(root, "zh", "{\"a\":\"ZH-A\",\"b\":\"ZH-B\"}");
            writeCatalog(root, "zh-Hans", "{\"a\":\"ZH-HANS-A\"}");

            CatalogMessageSource source = new CatalogMessageSource(
                    new PathMatchingResourcePatternResolver(), JsonMapper.builder().build(),
                    root.toUri().toString(), _ -> false);

            Locale ptBr = Locale.forLanguageTag("pt-BR");
            assertEquals("PT-BR-A", source.getMessage("a", null, ptBr));
            assertEquals("PT-B", source.getMessage("b", null, ptBr));
            assertEquals("EN-C", source.getMessage("c", null, ptBr));
            assertEquals(Map.of("a", "PT-BR-A", "b", "PT-B", "c", "EN-C"), source.patterns(ptBr, ""));

            Locale zhHansCn = Locale.forLanguageTag("zh-Hans-CN");
            assertEquals("ZH-HANS-A", source.getMessage("a", null, zhHansCn));
            assertEquals("ZH-B", source.getMessage("b", null, zhHansCn));
            assertEquals("EN-C", source.getMessage("c", null, zhHansCn));
            assertEquals(Map.of("a", "ZH-HANS-A", "b", "ZH-B", "c", "EN-C"), source.patterns(zhHansCn, ""));
        }

        @Test
        void supportsCustomDefaultLocaleAndRejectsInvalidDefaultLocale(@TempDir Path root) throws IOException {
            writeCatalog(root, "ko", "{\"greeting\":\"안녕하세요\",\"onlyKo\":\"한국어\"}");
            writeCatalog(root, "pt-BR", "{\"greeting\":\"Olá\"}");

            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            JsonMapper mapper = JsonMapper.builder().build();
            CatalogMessageSource source = new CatalogMessageSource(
                    resolver, mapper, root.toUri().toString(), _ -> false, Locale.KOREAN);

            assertEquals("안녕하세요", source.getMessage("greeting", null, null));
            assertEquals("안녕하세요", source.getMessage("greeting", null, Locale.FRENCH));
            assertEquals("Olá", source.getMessage("greeting", null, Locale.forLanguageTag("pt-BR")));
            assertEquals("한국어", source.getMessage("onlyKo", null, Locale.forLanguageTag("pt-BR")));
            assertEquals(Map.of("greeting", "Olá", "onlyKo", "한국어"),
                    source.patterns(Locale.forLanguageTag("pt-BR"), ""));

            assertThrows(NullPointerException.class,
                    () -> new CatalogMessageSource(resolver, mapper, root.toUri().toString(), _ -> false, nullValue()));
            assertThrows(IllegalArgumentException.class,
                    () -> new CatalogMessageSource(resolver, mapper, root.toUri().toString(), _ -> false, Locale.ROOT));
            assertThrows(IllegalArgumentException.class,
                    () -> new CatalogMessageSource(resolver, mapper, root.toUri().toString(), _ -> false, Locale.of("..")));
        }

        private static void writeCatalog(Path root, String tag, String json) throws IOException {
            Path dir = root.resolve(tag);
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("messages.json"), json, StandardCharsets.UTF_8);
        }
    }
}
