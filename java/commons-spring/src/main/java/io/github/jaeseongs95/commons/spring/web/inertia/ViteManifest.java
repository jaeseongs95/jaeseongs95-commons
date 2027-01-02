// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import tools.jackson.databind.JsonNode;

/**
 * The manifest of a Vite build: which files a chunk needs. What each chunk needs is worked out once, so a request only joins the lists of the chunks it asks for. Which
 * keys a page needs is the application's to say.
 */
public final class ViteManifest {
    private static final Assets NONE = new Assets(List.of(), List.of());

    private final Map<String, String> files;
    private final Map<String, Assets> chunks;

    /**
     * Reads a manifest.
     *
     * @param manifest the JSON of the manifest, as Vite writes it
     * @param base the address of the built files, put before the name of each file, such as {@code /assets/}
     */
    public ViteManifest(JsonNode manifest, String base) {
        Objects.requireNonNull(base, "base");
        Map<String, String> named = new LinkedHashMap<>();
        Map<String, Assets> all = new LinkedHashMap<>();
        manifest.properties().forEach(chunk -> {
            JsonNode file = chunk.getValue().path("file");
            if (file.isString()) {
                named.put(chunk.getKey(), base + file.asString());
            }
            all.put(chunk.getKey(), closure(manifest, base, chunk.getKey()));
        });
        this.files = named;
        this.chunks = Map.copyOf(all);
    }

    /**
     * The file of a chunk itself, such as the script of an entry.
     *
     * @param key the key of the chunk in the manifest
     * @return the address of the file, empty when the build has no such chunk
     */
    public Optional<String> file(String key) {
        return Optional.ofNullable(files.get(key));
    }

    /**
     * The scripts and style sheets of the chunks and of all that they import at once, each once, in the order of the keys. What a chunk only imports when asked is not
     * among them, and a key the build lacks adds nothing.
     *
     * @param keys the keys of the chunks
     * @return the files
     */
    public Assets chunksOf(String... keys) {
        List<Assets> needed = Stream.of(keys).map(key -> chunks.getOrDefault(key, NONE)).toList();
        return new Assets(needed.stream().flatMap(chunk -> chunk.scripts().stream()).distinct().toList(),
                needed.stream().flatMap(chunk -> chunk.styles().stream()).distinct().toList());
    }

    /**
     * The files whose keys end with one of the texts, such as the parts of a font, in the order of the texts.
     *
     * @param suffixes the ends of the keys
     * @return the addresses of the files
     */
    public List<String> filesEndingWith(String... suffixes) {
        return Stream.of(suffixes)
                .flatMap(suffix -> files.entrySet().stream().filter(file -> file.getKey().endsWith(suffix)).map(Map.Entry::getValue))
                .toList();
    }

    private static Assets closure(JsonNode manifest, String base, String key) {
        Set<String> scripts = new LinkedHashSet<>();
        Set<String> styles = new LinkedHashSet<>();
        collect(manifest, base, key, new HashSet<>(), scripts, styles);
        return new Assets(List.copyOf(scripts), List.copyOf(styles));
    }

    private static void collect(JsonNode manifest, String base, String key, Set<String> seen, Set<String> scripts, Set<String> styles) {
        if (!seen.add(key)) {
            return;
        }
        JsonNode chunk = manifest.path(key);
        JsonNode file = chunk.path("file");
        if (file.isString()) {
            scripts.add(base + file.asString());
        }
        chunk.path("css").forEach(style -> styles.add(base + style.asString()));
        chunk.path("imports").forEach(imported -> collect(manifest, base, imported.asString(), seen, scripts, styles));
    }

    /**
     * The files of chunks.
     *
     * @param scripts the scripts
     * @param styles the style sheets
     */
    public record Assets(List<String> scripts, List<String> styles) {

        /** Keeps unchangeable copies. */
        public Assets {
            scripts = List.copyOf(scripts);
            styles = List.copyOf(styles);
        }
    }
}
