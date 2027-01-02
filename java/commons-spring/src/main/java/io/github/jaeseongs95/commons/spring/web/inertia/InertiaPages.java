// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.validation.BindingResult;
import org.springframework.web.util.WebUtils;

import io.github.jaeseongs95.commons.base.LocalAddress;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes a page model in the protocol of Inertia: the first request of a browser gets an HTML document ({@link InertiaDocument}) that holds the page as JSON, and every
 * later request of the page itself (it carries {@value #INERTIA}) gets the JSON alone. The JSON names the component, its properties, the address and the build of the
 * frontend.
 */
public final class InertiaPages {
    /** The header of a request that a page sends by itself, and of the answer to it. */
    public static final String INERTIA = "X-Inertia";
    /** The header in which a page tells its build of the frontend. */
    public static final String INERTIA_VERSION = "X-Inertia-Version";
    /** The header that has the browser load an address anew. */
    public static final String INERTIA_LOCATION = "X-Inertia-Location";

    private static final MediaType JSON_TYPE = new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8);
    private static final MediaType HTML_TYPE = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final String version;
    private final JsonMapper json;
    private final SharedProps shared;
    private final HistoryPolicy history;
    private final Documents documents;
    private final Settings settings;

    /**
     * Pages of one build of a frontend.
     *
     * @param version what names the build, such as the digest of its manifest: a page of another build has to be loaded anew
     * @param json writes the properties of a page; {@link RecordModelIntrospector} says what a page may read of the model
     * @param shared what every page is told beside its own properties
     * @param history how the browser keeps a page in its history
     * @param documents the document of a first visit
     * @param settings the headers of the answers
     */
    public InertiaPages(String version, JsonMapper json, SharedProps shared, HistoryPolicy history, Documents documents, Settings settings) {
        this.version = Objects.requireNonNull(version, "version");
        this.json = Objects.requireNonNull(json, "json");
        this.shared = Objects.requireNonNull(shared, "shared");
        this.history = Objects.requireNonNull(history, "history");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Whether a page sent the request by itself, so that it gets the JSON of the next page.
     *
     * @param request the request
     * @return {@code true} for a request of a page
     */
    public static boolean fromPage(HttpServletRequest request) {
        return "true".equals(request.getHeader(INERTIA));
    }

    /**
     * The address the browser asked for, with its query, also when the error page of the container answers it.
     *
     * @param request the request
     * @return the address
     */
    public static String address(HttpServletRequest request) {
        Object failed = request.getAttribute(WebUtils.ERROR_REQUEST_URI_ATTRIBUTE);
        String path = failed instanceof String address ? address : request.getRequestURI();
        String query = request.getQueryString();
        return query == null || query.isEmpty() ? path : path + "?" + query;
    }

    /**
     * Whether the page that sent the request belongs to another build of the frontend, so the browser has to load it anew.
     *
     * @param request the request
     * @return {@code true} for a read of a page of another build
     */
    public boolean outdated(HttpServletRequest request) {
        String told = request.getHeader(INERTIA_VERSION);
        return fromPage(request) && "GET".equals(request.getMethod()) && told != null && !Objects.equals(version, told);
    }

    /**
     * What an answer of a page depends on, the value of its {@code Vary} header.
     *
     * @return the value
     */
    public String vary() {
        return settings.vary();
    }

    /**
     * The page of a component. The properties are the model without its binding results, an empty {@code errors}, and what {@link SharedProps} adds, which may replace
     * {@code errors}.
     *
     * @param component the name of the component
     * @param model the model of the handler
     * @param request the request
     * @param locale the language of the request
     * @return the page, ready to be sent
     */
    public Rendered render(String component, Map<String, ? extends @Nullable Object> model, HttpServletRequest request, Locale locale) {
        Map<String, @Nullable Object> properties = new LinkedHashMap<>();
        model.forEach((name, value) -> {
            if (!name.startsWith(BindingResult.MODEL_KEY_PREFIX)) {
                properties.put(name, value);
            }
        });
        JsonNode own = json.valueToTree(properties);
        properties.put("errors", Map.of());
        properties.putAll(shared.of(component, own, model, request, locale));
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("component", component);
        page.put("props", properties);
        page.put("url", shownAddress(request));
        page.put("version", version);
        switch (history.of(component, properties, request)) {
            case ENCRYPT -> page.put("encryptHistory", true);
            case CLEAR -> page.put("clearHistory", true);
            case PLAIN -> {
                // the protocol says nothing about the history of such a page
            }
        }
        String data = json.writeValueAsString(page);
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.VARY, settings.vary());
        if (fromPage(request)) {
            headers.add(INERTIA, "true");
            return new Rendered(JSON_TYPE, headers, data);
        }
        headers.setCacheControl(settings.cacheControl());
        return new Rendered(HTML_TYPE, headers, documents.of(component, properties, request, locale).html(data));
    }

    // the address the browser shows: that of the page, also when the page came as the answer to one of its forms
    private String shownAddress(HttpServletRequest request) {
        String sender = request.getHeader(settings.addressHeader());
        boolean form = !"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod());
        return form && sender != null && LocalAddress.isLocal(sender, settings.maxAddressLength()) ? sender : address(request);
    }

    /** What every page is told beside its own properties. */
    @FunctionalInterface
    public interface SharedProps {
        /**
         * The properties to add to a page.
         *
         * @param component the name of the component
         * @param page the JSON of the page's own properties, such as to collect the ids whose names the page needs
         * @param model the model of the handler
         * @param request the request
         * @param locale the language of the request
         * @return the properties
         */
        Map<String, @Nullable Object> of(String component, JsonNode page, Map<String, ? extends @Nullable Object> model, HttpServletRequest request, Locale locale);
    }

    /** How the browser keeps a page in its history. */
    public enum History {
        /** As it is. */
        PLAIN,
        /** Encrypted, so that the pages can be forgotten; a browser can encrypt only at an address it trusts. */
        ENCRYPT,
        /** As it is, and the key of the encrypted pages before it is forgotten. */
        CLEAR
    }

    /** Chooses how the browser keeps each page. */
    @FunctionalInterface
    public interface HistoryPolicy {
        /**
         * How the browser keeps a page.
         *
         * @param component the name of the component
         * @param props all properties of the page
         * @param request the request
         * @return the way
         */
        History of(String component, Map<String, @Nullable Object> props, HttpServletRequest request);
    }

    /** The document of a first visit. */
    @FunctionalInterface
    public interface Documents {
        /**
         * The document of a page.
         *
         * @param component the name of the component
         * @param props all properties of the page
         * @param request the request
         * @param locale the language of the request
         * @return the document
         */
        InertiaDocument of(String component, Map<String, @Nullable Object> props, HttpServletRequest request, Locale locale);
    }

    /**
     * The headers of the answers.
     *
     * @param addressHeader the header in which a page that sends a form tells its own address
     * @param maxAddressLength the most {@code char} units of such an address; a longer one is not shown
     * @param vary what an answer depends on, such as the headers of the protocol and of the device
     * @param cacheControl how an HTML document is kept
     */
    public record Settings(String addressHeader, int maxAddressLength, String vary, CacheControl cacheControl) {

        /**
         * Refuses missing values.
         *
         * @throws IllegalArgumentException when {@code maxAddressLength} is less than 1
         */
        public Settings {
            Objects.requireNonNull(addressHeader, "addressHeader");
            Objects.requireNonNull(vary, "vary");
            Objects.requireNonNull(cacheControl, "cacheControl");
            if (maxAddressLength < 1) {
                throw new IllegalArgumentException("maxAddressLength must be positive: " + maxAddressLength);
            }
        }
    }

    /**
     * A page ready to be sent.
     *
     * @param type the content type
     * @param headers the headers of the answer
     * @param body the HTML or the JSON
     */
    public record Rendered(MediaType type, HttpHeaders headers, String body) {
    }
}
