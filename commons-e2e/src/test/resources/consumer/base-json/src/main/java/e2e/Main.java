// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.json.CanonicalJson;
import io.github.jaeseongs95.commons.json.Json;

public final class Main {
    public static void main(String[] args) {
        System.out.println("e2e.digest=" + Digests.sha256Hex("abc"));
        var document = Json.MAPPER.readTree("{ \"b\": 2, \"a\": \"x\" }");
        System.out.println("e2e.canonical=" + CanonicalJson.of(document));
        System.out.println("e2e.canonical.digest=" + CanonicalJson.digest(document));
    }
}
