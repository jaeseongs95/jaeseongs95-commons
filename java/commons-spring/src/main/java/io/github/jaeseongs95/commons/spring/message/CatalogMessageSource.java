// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring's {@link MessageSource} over JSON catalogs, {@code <location>/<tag>/*.json} (one flat key
 * to {@link CatalogPattern} object per file). Catalog tags support BCP 47 language, script, and
 * region subtags such as {@code en}, {@code ko-KR}, {@code pt-BR}, {@code zh-Hans}, or
 * {@code zh-Hant-TW}. The application registers it as the bean named {@code messageSource} and
 * supplies the catalog location (for example {@code classpath*:locales}), a predicate identifying
 * non-sentence metadata keys, and optionally the default source {@link Locale} (which defaults to
 * {@link Locale#ENGLISH}).
 *
 * <p>Arguments: a single {@code Map} is the named arguments of the pattern; anything else is
 * positional, named {@code 0}, {@code 1}, and so on. An argument the map lacks is written as
 * {@code {name}}, so a missing value is seen. An argument that is a {@code MessageSourceResolvable}
 * (a field name of a validation error) is translated first, as Spring's own sources do.
 *
 * <p>A sentence that changes with a value (what ICU wrote as {@code select} or {@code plural}) has
 * one catalog key per wording, {@code <key>#<argument>=<selector>}, and {@code {argument}} in the
 * sentence stands for the wording the argument's value picks: an enum constant's name, a string,
 * or a whole number's digits; {@code other} when no key has that selector. The wording is itself a
 * pattern and takes the same arguments.
 *
 * <p>Lookup follows a BCP 47 fallback chain from most specific to least specific and ends at the
 * configured default source locale (for example, {@code zh-Hans-CN} &rarr; {@code zh-Hans} &rarr;
 * {@code zh} &rarr; default locale, or {@code pt-BR} &rarr; {@code pt} &rarr; default locale).
 * Patterns are compiled when a catalog is first read, so a broken one fails on its first lookup.
 * So does a catalog that is not one JSON object, has a value that is no string, or has one key twice,
 * in one file or in two of the same language: which of them would win is an accident of the scan.
 */
public final class CatalogMessageSource extends AbstractMessageSource {
    private static final String OTHER = "other";
    private static final Pattern LANGUAGE = Pattern.compile("^[a-z]{2,8}(?:-[A-Z][a-z]{3})?(?:-(?:[A-Z]{2}|[0-9]{3}))?$");

    private final ResourcePatternResolver resources;
    private final JsonMapper mapper;
    /** The folder of the catalogs as a resource pattern, without a trailing slash. */
    private final String location;
    /** The keys that are no sentences. */
    private final Predicate<String> metadataKeys;
    private final Locale defaultLocale;
    private final String defaultTag;
    private final Map<String, Map<String, Sentence>> catalogs = new ConcurrentHashMap<>();
    private final Map<String, Map<String, String>> rawCatalogs = new ConcurrentHashMap<>();
    private volatile @Nullable Map<String, List<Resource>> discoveredResources;

    /**
     * Creates a catalog-backed message source using {@link Locale#ENGLISH} as the default source
     * locale.
     *
     * @param resources finds the catalog files
     * @param mapper reads them
     * @param location the folder of the catalogs as a resource pattern, without a trailing slash
     * @param metadataKeys true for a key that is a record about the catalog and no sentence
     * @throws NullPointerException when any argument is null
     */
    public CatalogMessageSource(ResourcePatternResolver resources, JsonMapper mapper, String location, Predicate<String> metadataKeys) {
        this(resources, mapper, location, metadataKeys, Locale.ENGLISH);
    }

    /**
     * Creates a catalog-backed message source with an explicit default source locale.
     *
     * @param resources finds the catalog files
     * @param mapper reads them
     * @param location the folder of the catalogs as a resource pattern, without a trailing slash
     * @param metadataKeys true for a key that is a record about the catalog and no sentence
     * @param defaultLocale the fallback source locale whose BCP 47 tag matches the catalog layout
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code defaultLocale} does not produce a valid BCP 47
     *     catalog tag
     */
    public CatalogMessageSource(
            ResourcePatternResolver resources,
            JsonMapper mapper,
            String location,
            Predicate<String> metadataKeys,
            Locale defaultLocale) {
        this.resources = Objects.requireNonNull(resources, "resources");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        String nonNullLocation = Objects.requireNonNull(location, "location");
        this.location = nonNullLocation.endsWith("/") ? nonNullLocation.substring(0, nonNullLocation.length() - 1) : nonNullLocation;
        this.metadataKeys = Objects.requireNonNull(metadataKeys, "metadataKeys");
        Locale nonNullDefault = Objects.requireNonNull(defaultLocale, "defaultLocale");
        this.defaultTag = validatedDefaultTag(nonNullDefault);
        this.defaultLocale = Locale.forLanguageTag(this.defaultTag);
    }

    private static String validatedDefaultTag(Locale defaultLocale) {
        String tag = defaultLocale.toLanguageTag();
        if ("und".equals(tag) || !LANGUAGE.matcher(tag).matches()) {
            throw new IllegalArgumentException("The default locale must have a valid BCP 47 catalog tag.");
        }
        return tag;
    }

    /** A call without a locale is answered in the configured default source locale, not in the JVM's language. */
    @Override
    protected @Nullable String getMessageInternal(@Nullable String code, Object @Nullable [] args, @Nullable Locale locale) {
        if (code == null) {
            return null;
        }
        List<String> chain = fallbackTags(locale);
        String language = primaryTag(chain);
        Sentence sentence = sentence(code, chain);
        return sentence == null
                ? getMessageFromParent(code, args, locale == null ? defaultLocale : locale)
                : format(language, sentence, parameters(args, locale == null ? defaultLocale : locale));
    }

    /** The default message of a caller is a finished text and no pattern. */
    @Override
    protected String renderDefaultMessage(String defaultMessage, Object @Nullable [] args, @Nullable Locale locale) {
        return defaultMessage;
    }

    /** The compiled pattern of the sentence alone, with its arguments in the order of {@code CatalogPattern.names()}; the wordings they pick are {@link #getMessageInternal}'s. */
    @Override
    protected @Nullable MessageFormat resolveCode(String code, @Nullable Locale locale) {
        List<String> chain = fallbackTags(locale);
        String language = primaryTag(chain);
        Sentence sentence = sentence(code, chain);
        return sentence == null ? null : compiled(language, sentence.pattern());
    }

    /** One catalog key: its pattern and the wordings its arguments pick (argument name, then selector). */
    private record Sentence(String key, CatalogPattern pattern, @Nullable Map<String, Map<String, CatalogPattern>> wordings) {
    }

    private @Nullable Sentence sentence(String code, List<String> chain) {
        for (String tag : chain) {
            Sentence found = catalog(tag).get(code);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private List<String> fallbackTags(@Nullable Locale locale) {
        Locale effective = locale == null ? defaultLocale : locale;
        String language = effective.getLanguage();
        if (language.isEmpty() || !LANGUAGE.matcher(language).matches()) {
            return List.of(defaultTag);
        }
        String script = effective.getScript();
        String country = effective.getCountry();
        List<String> chain = new ArrayList<>(4);
        if (!script.isEmpty() && !country.isEmpty()) {
            addIfValidTag(chain, language + "-" + script + "-" + country);
        }
        if (!script.isEmpty()) {
            addIfValidTag(chain, language + "-" + script);
        }
        if (!country.isEmpty()) {
            addIfValidTag(chain, language + "-" + country);
        }
        addIfValidTag(chain, language);
        if (!chain.contains(defaultTag)) {
            chain.add(defaultTag);
        }
        return chain;
    }

    private static void addIfValidTag(List<String> chain, String tag) {
        if (LANGUAGE.matcher(tag).matches() && !chain.contains(tag)) {
            chain.add(tag);
        }
    }

    /** The most specific tag in {@code chain} that has a non-empty catalog, or the default source tag. */
    private String primaryTag(List<String> chain) {
        for (String tag : chain) {
            if (tag.equals(defaultTag)) {
                return tag;
            }
            if (!catalog(tag).isEmpty()) {
                return tag;
            }
        }
        return defaultTag;
    }

    private Map<String, Sentence> catalog(String language) {
        Map<String, Sentence> cached = catalogs.get(language);
        if (cached != null) {
            return cached;
        }
        if (!discovered().containsKey(language)) {
            return Map.of();
        }
        return catalogs.computeIfAbsent(language, this::load);
    }

    /**
     * The patterns of the catalog that answers {@code locale}, as written (not formatted), for the
     * keys that start with {@code prefix}. Entries are merged along the BCP 47 fallback chain so
     * more specific tags override broader tags and the default source locale.
     *
     * @param locale the target locale, or {@code null} for the default source locale
     * @param prefix key prefix filter
     * @return an unmodifiable sorted map of matching keys to raw catalog patterns
     * @throws NullPointerException when {@code prefix} is null
     */
    public Map<String, String> patterns(@Nullable Locale locale, String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        List<String> chain = fallbackTags(locale);
        Map<String, String> result = new TreeMap<>();
        for (int i = chain.size() - 1; i >= 0; i--) {
            raw(chain.get(i)).forEach((key, text) -> {
                if (key.startsWith(prefix)) {
                    result.put(key, text);
                }
            });
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<String, String> raw(String language) {
        Map<String, String> cached = rawCatalogs.get(language);
        if (cached != null) {
            return cached;
        }
        if (!discovered().containsKey(language)) {
            return Map.of();
        }
        return rawCatalogs.computeIfAbsent(language, this::read);
    }

    private Map<String, String> read(String language) {
        List<Resource> files = discovered().getOrDefault(language, List.of());
        if (files.isEmpty()) {
            return Map.of();
        }
        Map<String, String> patterns = new LinkedHashMap<>();
        try {
            for (Resource file : files) {
                try (InputStream in = file.getInputStream()) {
                    for (Map.Entry<String, JsonNode> entry : entries(file, in)) {
                        String key = entry.getKey();
                        if (metadataKeys.test(key)) {
                            continue;
                        }
                        if (!entry.getValue().isString()) {
                            throw refused(file, "the value of " + key + " is no string", null);
                        }
                        if (patterns.put(key, entry.getValue().stringValue()) != null) {
                            throw refused(file, "the key " + key + " is in two files of " + language, null);
                        }
                    }
                }
            }
        } catch (IOException cause) {
            throw new IllegalStateException("The message catalog of " + language + " could not be read.", cause);
        }
        return patterns;
    }

    /** The entries of one catalog file, which is one object with each key once. */
    private Set<Map.Entry<String, JsonNode>> entries(Resource file, InputStream in) {
        JsonNode body;
        try {
            // Whatever the caller's mapper allows: a key written twice would keep the last without a word.
            body = mapper.reader().with(StreamReadFeature.STRICT_DUPLICATE_DETECTION).readTree(in);
        } catch (JacksonException cause) {
            throw refused(file, cause.getOriginalMessage(), cause);
        }
        if (!body.isObject()) {
            throw refused(file, "it is no JSON object", null);
        }
        return body.properties();
    }

    private static IllegalStateException refused(Resource file, String why, @Nullable Throwable cause) {
        return new IllegalStateException("The message catalog file " + file.getDescription() + " is not valid: " + why, cause);
    }

    /**
     * Discovers all available {@code <location>/<language>/*.json} catalog files once, so unknown request locales never trigger
     * per-locale {@link ResourcePatternResolver#getResources} scans or unbounded resolver cache growth.
     */
    private Map<String, List<Resource>> discovered() {
        Map<String, List<Resource>> found = discoveredResources;
        if (found != null) {
            return found;
        }
        synchronized (this) {
            found = discoveredResources;
            if (found != null) {
                return found;
            }
            Map<String, List<Resource>> byLanguage = new LinkedHashMap<>();
            try {
                for (Resource file : resources.getResources(location + "/*/*.json")) {
                    String language = languageSegmentOf(file);
                    if (language != null) {
                        byLanguage.computeIfAbsent(language, _ -> new ArrayList<>()).add(file);
                    }
                }
            } catch (IOException cause) {
                throw new IllegalStateException("The message catalogs under " + location + " could not be discovered.", cause);
            }
            Map<String, List<Resource>> frozen = new HashMap<>(byLanguage.size());
            byLanguage.forEach((lang, list) -> frozen.put(lang, List.copyOf(list)));
            found = Map.copyOf(frozen);
            discoveredResources = found;
            return found;
        }
    }

    private static @Nullable String languageSegmentOf(Resource resource) throws IOException {
        String path = resource.getURL().getPath();
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash <= 0) {
            return null;
        }
        int prevSlash = path.lastIndexOf('/', lastSlash - 1);
        if (prevSlash < 0) {
            return null;
        }
        String segment = path.substring(prevSlash + 1, lastSlash);
        return LANGUAGE.matcher(segment).matches() ? segment : null;
    }

    private Map<String, Sentence> load(String language) {
        Map<String, String> patterns = raw(language);
        Map<String, Map<String, Map<String, CatalogPattern>>> wordings = new HashMap<>();
        Map<String, Sentence> sentences = new HashMap<>();
        patterns.forEach((key, text) -> {
            int mark = key.indexOf('#');
            try {
                if (mark < 0) {
                    sentences.put(key, new Sentence(key, CatalogPattern.parse(text), null));
                    return;
                }
                String base = key.substring(0, mark);
                String selection = key.substring(mark + 1);
                int equals = selection.indexOf('=');
                if (equals <= 0 || selection.indexOf('#') >= 0) {
                    throw new IllegalArgumentException("A wording key is <key>#<argument>=<selector>.");
                }
                wordings.computeIfAbsent(base, _ -> new LinkedHashMap<>()).computeIfAbsent(selection.substring(0, equals), _ -> new LinkedHashMap<>())
                        .put(selection.substring(equals + 1), CatalogPattern.parse(text));
            } catch (IllegalArgumentException cause) {
                throw new IllegalStateException("The message " + key + " of " + language + " is not valid: " + cause.getMessage(), cause);
            }
        });
        wordings.forEach((base, byArgument) -> {
            Sentence main = sentences.get(base);
            if (main == null) {
                throw new IllegalStateException("The wordings of " + base + " in " + language + " have no sentence.");
            }
            byArgument.forEach((argument, bySelector) -> {
                if (!main.pattern().names().contains(argument) || !bySelector.containsKey(OTHER)) {
                    throw new IllegalStateException("The wordings of " + base + "#" + argument + " in " + language + " must be an argument of the sentence and have \"other\".");
                }
            });
            sentences.put(base, new Sentence(base, main.pattern(), byArgument));
        });
        return sentences;
    }

    private Map<String, @Nullable Object> parameters(Object @Nullable [] args, Locale locale) {
        if (args != null && args.length == 1 && args[0] instanceof Map<?, ?> named) {
            Map<String, @Nullable Object> parameters = new HashMap<>();
            named.forEach((name, value) -> parameters.put(String.valueOf(name), resolveArguments(new Object[] {value}, locale)[0]));
            return parameters;
        }
        Object[] resolved = resolveArguments(args, locale);
        Map<String, @Nullable Object> positional = new HashMap<>();
        for (int index = 0; index < resolved.length; index++) {
            positional.put(Integer.toString(index), resolved[index]);
        }
        return positional;
    }

    private String format(String language, Sentence sentence, Map<String, @Nullable Object> parameters) {
        return format(language, sentence.key(), sentence.pattern(), sentence.wordings(), parameters);
    }

    private String format(String language, String key, CatalogPattern pattern, @Nullable Map<String, Map<String, CatalogPattern>> wordings, Map<String, @Nullable Object> parameters) {
        @Nullable Object[] arguments = new @Nullable Object[pattern.names().size()];
        for (int index = 0; index < arguments.length; index++) {
            String name = pattern.names().get(index);
            Map<String, CatalogPattern> choices = wordings == null ? null : wordings.get(name);
            if (choices != null) {
                CatalogPattern wording = Objects.requireNonNull(choices.getOrDefault(selector(parameters.get(name), choices), choices.get(OTHER)));
                arguments[index] = format(language, key, wording, null, parameters);
            } else if (pattern.numericNames().contains(name)) {
                Object value = parameters.get(name);
                if (value == null) {
                    throw new IllegalArgumentException("The number " + name + " of " + key + " is not given.");
                }
                arguments[index] = value;
            } else if (parameters.containsKey(name)) {
                arguments[index] = parameters.get(name);
            } else {
                arguments[index] = "{" + name + "}";
            }
        }
        MessageFormat format = compiled(language, pattern);
        synchronized (format) { // MessageFormat is not safe for concurrent use.
            return format.format(arguments);
        }
    }

    private MessageFormat compiled(String language, CatalogPattern pattern) {
        return formats.computeIfAbsent(new FormatKey(language, pattern), _ -> pattern.format(Locale.forLanguageTag(language)));
    }

    // ceiling: one compiled format per language and pattern; the bound is languages x catalog keys, not callers or arguments.
    private final Map<FormatKey, MessageFormat> formats = new ConcurrentHashMap<>();

    private record FormatKey(String language, CatalogPattern pattern) {
    }

    /** The text a value picks a wording by. */
    private static String selector(@Nullable Object value, Map<String, CatalogPattern> choices) {
        int maxSelectorLength = 0;
        for (String key : choices.keySet()) {
            maxSelectorLength = Math.max(maxSelectorLength, key.length());
        }
        return switch (value) {
            case null -> OTHER;
            case Enum<?> constant -> constant.name();
            case Byte whole -> whole.toString();
            case Short whole -> whole.toString();
            case Integer whole -> whole.toString();
            case Long whole -> whole.toString();
            case Float fraction -> Float.isFinite(fraction) ? normalizeDecimal(new BigDecimal(Float.toString(fraction)), maxSelectorLength) : OTHER;
            case Double fraction -> Double.isFinite(fraction) ? normalizeDecimal(new BigDecimal(Double.toString(fraction)), maxSelectorLength) : OTHER;
            case BigDecimal decimal -> normalizeDecimal(decimal, maxSelectorLength);
            default -> value.toString();
        };
    }

    private static String normalizeDecimal(BigDecimal value, int maxSelectorLength) {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        int signChars = value.signum() < 0 ? 1 : 0;
        long rawScale = value.scale();
        // When scale <= 0, the plain decimal length is invariant under stripTrailingZeros(), which can overflow int scale near Integer.MIN_VALUE.
        if (rawScale <= 0) {
            long integerLength = signChars + ((long) value.precision() - rawScale);
            if (integerLength > maxSelectorLength) {
                return OTHER;
            }
        }
        BigDecimal normalized = value.stripTrailingZeros();
        long scale = normalized.scale();
        long integerDigits = normalized.precision() - scale;
        long plainLength = scale <= 0
                ? signChars + integerDigits
                : (integerDigits > 0 ? signChars + integerDigits + 1 + scale : signChars + 2 + scale);
        if (plainLength > maxSelectorLength) {
            return OTHER;
        }
        return normalized.toPlainString();
    }
}
