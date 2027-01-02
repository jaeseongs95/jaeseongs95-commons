// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

import org.springframework.context.support.DefaultMessageSourceResolvable;

import io.github.jaeseongs95.commons.base.PhraseCatalog;

/**
 * The arguments of a message, where an argument that is itself a phrase of the product is a message of its own: it becomes a {@link DefaultMessageSourceResolvable}, which
 * the message source translates in the language of the sentence around it, with the values in the phrase read the same way. An argument that no phrase matches stays the
 * text it is. A phrase that has no translation is shown as the text it matched.
 */
public final class NestedArguments {

    private final BiFunction<String, String, Optional<PhraseCatalog.Match>> phrases;

    /**
     * The arguments read with these phrases.
     *
     * @param phrases what phrase an argument of a scope is, such as {@link PhraseCatalog#match}; the arguments of a match are parts of the text it matched, shorter than
     *     it, since each of them is read again
     * @throws NullPointerException when {@code phrases} is {@code null}
     */
    public NestedArguments(BiFunction<String, String, Optional<PhraseCatalog.Match>> phrases) {
        this.phrases = Objects.requireNonNull(phrases, "phrases");
    }

    /**
     * The arguments of a sentence of one scope.
     *
     * @param scope where the phrases are looked for
     * @param arguments the arguments as texts
     * @return a new array with each argument as its phrase, or as the text it is
     * @throws NullPointerException when an argument of this method or an element is {@code null}
     */
    public Object[] of(String scope, List<String> arguments) {
        Objects.requireNonNull(scope, "scope");
        return arguments.stream().map(argument -> read(scope, argument)).toArray();
    }

    private Object read(String scope, String argument) {
        return phrases.apply(scope, Objects.requireNonNull(argument, "argument"))
                .<Object>map(phrase -> new DefaultMessageSourceResolvable(new String[] {phrase.key()}, of(scope, phrase.arguments()), argument))
                .orElse(argument);
    }
}
