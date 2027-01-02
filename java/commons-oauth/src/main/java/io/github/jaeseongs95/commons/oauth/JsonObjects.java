// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.json.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

/** Reads a JSON object that somebody else wrote: strict UTF-8, no name twice, nothing behind the object. */
final class JsonObjects {

    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {
    };

    private JsonObjects() {
    }

    /** The members of the object, which cannot be changed; empty when the bytes are no such object. */
    static Optional<Map<String, Object>> read(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return unmodifiable(Json.MAPPER.readValue(text, OBJECT));
        } catch (CharacterCodingException | JacksonException unreadable) {
            return Optional.empty();
        }
    }

    /** The JSON text null is read as no map at all, which is no object either. */
    private static Optional<Map<String, Object>> unmodifiable(@Nullable Map<String, Object> members) {
        return Optional.ofNullable(members).map(Collections::unmodifiableMap);
    }
}
