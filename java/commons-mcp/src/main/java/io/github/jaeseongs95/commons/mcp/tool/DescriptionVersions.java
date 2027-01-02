// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.util.Objects;
import java.util.function.Function;

import io.github.jaeseongs95.commons.base.Deprecation;
import io.github.jaeseongs95.commons.base.Deprecations;
import io.github.jaeseongs95.commons.mcp.schema.SchemaDocument;

/**
 * The version marker that stands in front of every tool description, as the model reads it: {@code [product version]}. It is the version of the server, so it moves
 * with every release by itself. It tells a client that holds a description with another version that it holds a stale definition and has to connect again.
 *
 * <p>A deprecated tool or top-level argument gets the notice of the application in front of its description, right after the version marker and followed by one
 * space, so a model reads it before anything else of the description.
 *
 * @param <K> the kinds of the deprecated parts of the application
 */
public final class DescriptionVersions<K> {

    private final String product;
    private final String serverVersion;
    private final Deprecations<K> deprecations;
    private final K toolKind;
    private final K parameterKind;
    private final Function<Deprecation<K>, String> notice;

    /**
     * Marks with the version of the server.
     *
     * @param product the name in front of the version
     * @param serverVersion the version of the server
     * @param deprecations the deprecated parts; a tool is named by its name, a parameter as {@code tool.argument}
     * @param toolKind the kind of the deprecated tools
     * @param parameterKind the kind of the deprecated arguments
     * @param notice the sentence of a deprecation
     */
    public DescriptionVersions(String product, String serverVersion, Deprecations<K> deprecations, K toolKind, K parameterKind,
            Function<Deprecation<K>, String> notice) {
        this.product = Objects.requireNonNull(product, "product");
        this.serverVersion = Objects.requireNonNull(serverVersion, "serverVersion");
        this.deprecations = Objects.requireNonNull(deprecations, "deprecations");
        this.toolKind = Objects.requireNonNull(toolKind, "toolKind");
        this.parameterKind = Objects.requireNonNull(parameterKind, "parameterKind");
        this.notice = Objects.requireNonNull(notice, "notice");
    }

    /**
     * The version of the server.
     *
     * @return the version
     */
    public String serverVersion() {
        return serverVersion;
    }

    /**
     * The marker that stands in front of a description.
     *
     * @return the product and the version in brackets, followed by a space
     */
    public String marker() {
        return "[" + product + " " + serverVersion + "] ";
    }

    /**
     * The description of the tool with the marker in front, and the notice of a deprecated tool after it.
     *
     * @param tool the name of the tool
     * @param description its description
     * @return the marked description
     */
    public String stamp(String tool, String description) {
        return marker() + deprecations.find(toolKind, tool).map(this::sentence).orElse("") + description;
    }

    /**
     * Puts the notice in front of the description of every deprecated top-level argument of the tool.
     *
     * @param tool the name of the tool
     * @param input the input schema of the tool
     */
    public void markParameters(String tool, SchemaDocument input) {
        String prefix = tool + ".";
        for (Deprecation<K> deprecation : deprecations.of(parameterKind)) {
            if (deprecation.name().startsWith(prefix)) {
                String argument = deprecation.name().substring(prefix.length());
                input.describe(argument, sentence(deprecation) + input.description(argument).orElse(""));
            }
        }
    }

    private String sentence(Deprecation<K> deprecation) {
        return notice.apply(deprecation) + " ";
    }
}
