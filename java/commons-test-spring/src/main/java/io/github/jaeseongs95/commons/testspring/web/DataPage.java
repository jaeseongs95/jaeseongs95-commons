// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What an Inertia application gives a page: the component that draws it and its properties, read from the {@code data-page} script of a document or from the JSON that a page asked for itself.
 *
 * @param component the name of the component
 * @param url the address that the browser shows
 * @param props the properties of the page
 * @param fields where the application puts what the tools read
 */
public record DataPage(String component, String url, JsonNode props, Fields fields) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The names of an application.
     *
     * @param element the value of the {@code data-page} attribute of the script, which is the id of the element the application is drawn in
     * @param csrf the JSON pointer of the CSRF token among the properties
     */
    public record Fields(String element, String csrf) {
    }

    /**
     * The page of an answer: the JSON of a JSON answer, else the document.
     *
     * @param answer the answer of a request
     * @param fields the names of the application
     * @return the page
     * @throws UnsupportedEncodingException if the character set of the answer is unknown
     */
    public static DataPage of(ResultActions answer, Fields fields) throws UnsupportedEncodingException {
        MockHttpServletResponse response = answer.andReturn().getResponse();
        String body = response.getContentAsString();
        String type = response.getContentType();
        return type != null && type.startsWith("application/json") ? read(body, fields) : ofDocument(body, fields);
    }

    /**
     * The page that an HTML document starts.
     *
     * @param html the document
     * @param fields the names of the application
     * @return the page
     * @throws AssertionError if the document holds no page
     */
    public static DataPage ofDocument(String html, Fields fields) {
        Matcher data = Pattern.compile("<script data-page=\"" + Pattern.quote(fields.element()) + "\" type=\"application/json\">(.*?)</script>", Pattern.DOTALL).matcher(html);
        if (!data.find()) {
            throw new AssertionError("the answer holds no page: " + html);
        }
        return read(data.group(1), fields);
    }

    private static DataPage read(String json, Fields fields) {
        JsonNode page = JSON.readTree(json);
        return new DataPage(page.path("component").asString(), page.path("url").asString(), page.path("props"), Objects.requireNonNull(fields, "fields"));
    }

    /**
     * The property at a JSON pointer, such as {@code /page/items/0/id}.
     *
     * @param pointer the pointer
     * @return the node; a missing node where the page has none
     */
    public JsonNode at(String pointer) {
        return props.at(pointer);
    }

    /**
     * The text of the property at the pointer.
     *
     * @param pointer the pointer
     * @return the text, or {@code null} where the page has none or says null
     */
    public @Nullable String text(String pointer) {
        JsonNode value = at(pointer);
        return value.isMissingNode() || value.isNull() ? null : value.asString();
    }

    /**
     * Whether the property at the pointer is true.
     *
     * @param pointer the pointer
     * @return false also where there is none
     */
    public boolean flag(String pointer) {
        return at(pointer).booleanValue(false);
    }

    /**
     * The texts at a field of every entry of a list.
     *
     * @param list pointer of the list
     * @param field pointer within an entry; empty for the entries themselves
     * @return the texts
     */
    public List<String> texts(String list, String field) {
        return at(list).valueStream().map(entry -> field.isEmpty() ? entry : entry.at(field)).map(JsonNode::asString).toList();
    }

    /**
     * The entry of a list whose field has a text.
     *
     * @param list pointer of the list
     * @param field pointer within an entry
     * @param value the text
     * @return the entry
     * @throws AssertionError if no entry has it
     */
    public JsonNode entry(String list, String field, String value) {
        return at(list).valueStream().filter(one -> value.equals(one.at(field).asString(""))).findFirst()
                .orElseThrow(() -> new AssertionError("no entry with " + field + " = " + value + " in " + at(list)));
    }

    /**
     * The texts of an object by their names, such as what is wrong with the fields of a refused form.
     *
     * @param pointer pointer of the object
     * @return the texts by name; empty where there is none
     */
    public Map<String, String> entries(String pointer) {
        return at(pointer).propertyStream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().asString()));
    }

    /**
     * The CSRF token that the forms of the page send.
     *
     * @return the token
     * @throws AssertionError if the page has none
     */
    public String csrf() {
        String token = text(fields.csrf());
        if (token == null) {
            throw new AssertionError("the page " + component + " has no CSRF token");
        }
        return token;
    }

    /**
     * All that the page holds as one text, to show that something is, or is not, told to the browser.
     *
     * @return the properties as JSON
     */
    public String everything() {
        return props.toString();
    }
}
