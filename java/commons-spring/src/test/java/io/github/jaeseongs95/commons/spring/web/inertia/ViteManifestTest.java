// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class ViteManifestTest {

    private final ViteManifest manifest = new ViteManifest(JsonMapper.shared().readTree("""
            {
              "src/main.tsx": {"file": "main.js", "css": ["main.css"], "imports": ["_a"], "dynamicImports": ["_later"]},
              "_a": {"file": "a.js", "imports": ["_b"]},
              "_b": {"file": "b.js", "imports": ["_a"]},
              "_later": {"file": "later.js", "css": ["later.css"]},
              "src/kit.tsx": {"file": "kit.js", "css": ["kit.css"], "imports": ["_a", "src/main.tsx"]},
              "src/pages/tasks.tsx": {"file": "tasks.js", "css": ["kit.css"], "dynamicImports": ["_later"]},
              "fonts/subset.2.woff2": {"file": "two.woff2"},
              "fonts/subset.1.woff2": {"file": "one.woff2"}
            }
            """), "/app/");

    // TODO-CASE The chunks name all they import at once, each file once and in the order of the keys, without what is imported only when asked.
    @Test
    void everyImportedChunkOnce() {
        ViteManifest.Assets assets = manifest.chunksOf("src/main.tsx", "src/kit.tsx", "src/pages/tasks.tsx");

        assertThat(assets.scripts()).containsExactly("/app/main.js", "/app/a.js", "/app/b.js", "/app/kit.js", "/app/tasks.js");
        assertThat(assets.styles()).containsExactly("/app/main.css", "/app/kit.css");
    }

    // TODO-CASE A key the build lacks adds nothing, and the file of a chunk is found by its key.
    @Test
    void theUnknownAddsNothing() {
        assertThat(manifest.chunksOf("src/unknown.tsx")).isEqualTo(new ViteManifest.Assets(java.util.List.of(), java.util.List.of()));
        assertThat(manifest.file("src/main.tsx")).contains("/app/main.js");
        assertThat(manifest.file("src/unknown.tsx")).isEmpty();
    }

    // TODO-CASE The files whose keys end with the texts come in the order of the texts.
    @Test
    void filesByTheEndOfTheirKeys() {
        assertThat(manifest.filesEndingWith("subset.1.woff2", "subset.2.woff2", "subset.3.woff2")).containsExactly("/app/one.woff2", "/app/two.woff2");
    }
}
