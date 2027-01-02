// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.http.CacheControl;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.View;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class InertiaPagesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String VARY = "X-Inertia, X-Inertia-Version, User-Agent";

    private final InertiaPages pages = new InertiaPages("v1", JSON,
            (component, page, model, request, locale) -> {
                Map<String, @Nullable Object> shared = new LinkedHashMap<>();
                if (model.get("fieldErrors") != null) {
                    shared.put("errors", model.get("fieldErrors"));
                }
                shared.put("app", Map.of("language", locale.getLanguage(), "seen", page.path("name").asString("")));
                return shared;
            },
            (component, props, request) -> switch (component) {
                case "login" -> InertiaPages.History.CLEAR;
                case "tasks" -> InertiaPages.History.ENCRYPT;
                default -> InertiaPages.History.PLAIN;
            },
            (component, props, request, locale) -> new InertiaDocument(locale, "A <title> & more",
                    "<link rel=\"icon\" href=\"/favicon.svg\">\n", List.of("/app/main.css"), List.of(InertiaDocument.Preload.font("/app/a.woff2", "font/woff2")),
                    "/app/main.js", List.of("/app/a.js")),
            new InertiaPages.Settings("X-Page", 20, VARY, CacheControl.noStore().noTransform()));

    private static MockHttpServletRequest pageRequest(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("X-Inertia", "true");
        return request;
    }

    // TODO-CASE A first visit gets a document that holds the page, its assets and an escaped title, and no text of the page can end its script element.
    @Test
    void aFirstVisitGetsADocument() {
        InertiaPages.Rendered page = pages.render("tasks", Map.of("name", "</script><b>"), new MockHttpServletRequest("GET", "/tasks"), Locale.KOREAN);

        assertThat(page.type().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(page.headers().getFirst("Vary")).isEqualTo(VARY);
        assertThat(page.headers().getCacheControl()).isEqualTo("no-store, no-transform");
        assertThat(page.body()).startsWith("<!DOCTYPE html>\n<html lang=\"ko\">")
                .contains("<meta charset=\"UTF-8\">\n<link rel=\"icon\" href=\"/favicon.svg\">\n<title>A &lt;title&gt; &amp; more</title>",
                        "<link rel=\"stylesheet\" href=\"/app/main.css\">",
                        "<link rel=\"preload\" href=\"/app/a.woff2\" as=\"font\" type=\"font/woff2\" crossorigin>",
                        "<script type=\"module\" src=\"/app/main.js\"></script>", "<link rel=\"modulepreload\" href=\"/app/a.js\">",
                        "<script data-page=\"app\" type=\"application/json\">", "\\u003c/script>\\u003cb>", "<div id=\"app\"></div>")
                .doesNotContain("</script><b>");
    }

    // TODO-CASE A request of a page gets the JSON of the component, its properties with the shared ones, the address and the build.
    @Test
    void aPageGetsTheJson() {
        MockHttpServletRequest request = pageRequest("GET", "/tasks");
        request.setQueryString("project=P1");

        InertiaPages.Rendered page = pages.render("tasks", Map.of("name", "n", "org.springframework.validation.BindingResult.form", 1), request,
                Locale.ENGLISH);

        assertThat(page.type().toString()).isEqualTo("application/json;charset=UTF-8");
        assertThat(page.headers().getFirst("X-Inertia")).isEqualTo("true");
        JsonNode json = JSON.readTree(page.body());
        assertThat(json.path("component").asString()).isEqualTo("tasks");
        assertThat(json.path("url").asString()).isEqualTo("/tasks?project=P1");
        assertThat(json.path("version").asString()).isEqualTo("v1");
        assertThat(json.at("/props/name").asString()).isEqualTo("n");
        assertThat(json.at("/props/app/language").asString()).isEqualTo("en");
        assertThat(json.at("/props/app/seen").asString()).isEqualTo("n");
        assertThat(json.path("props").propertyNames()).containsExactlyInAnyOrder("name", "errors", "app");
        assertThat(json.at("/props/errors").isEmpty()).isTrue();
        assertThat(json.path("encryptHistory").asBoolean(false)).isTrue();
        assertThat(json.has("clearHistory")).isFalse();
    }

    // TODO-CASE The shared properties may fill the errors, and the history of a page is what the policy says.
    @Test
    void errorsAndHistory() {
        JsonNode login = JSON.readTree(pages.render("login", Map.of("fieldErrors", Map.of("name", "required")), pageRequest("GET", "/login"), Locale.ENGLISH)
                .body());
        JsonNode other = JSON.readTree(pages.render("other", Map.of(), pageRequest("GET", "/other"), Locale.ENGLISH).body());

        assertThat(login.at("/props/errors/name").asString()).isEqualTo("required");
        assertThat(login.path("clearHistory").asBoolean(false)).isTrue();
        assertThat(login.has("encryptHistory")).isFalse();
        assertThat(other.has("encryptHistory")).isFalse();
        assertThat(other.has("clearHistory")).isFalse();
    }

    // TODO-CASE A refused form is shown under the address its page sent only when that is a plain path of this server within the length, else under its own.
    @Test
    void aFormKeepsOnlyAPlainAddressOfThisServer() {
        for (String sent : new String[] {"/\\evil.example/x", "/items\\..", "/items\u0001", "/items\r\nX: 1", "/items#part", "//evil.example",
            "https://evil.example", "/" + "a".repeat(20)}) {
            assertThat(shownFor("POST", sent)).as(sent).isEqualTo("/items/send");
        }
        assertThat(shownFor("POST", "/items?project=P1")).isEqualTo("/items?project=P1");
        assertThat(shownFor("POST", "/" + "a".repeat(19))).isEqualTo("/" + "a".repeat(19));
        assertThat(shownFor("GET", "/items")).isEqualTo("/items/send");
    }

    private String shownFor(String method, String sent) {
        MockHttpServletRequest request = pageRequest(method, "/items/send");
        request.addHeader("X-Page", sent);
        return JSON.readTree(pages.render("items", Map.of(), request, Locale.ENGLISH).body()).path("url").asString();
    }

    // TODO-CASE The view resolver makes a page of a view name, and has a page of another build load anew with the same Vary.
    @Test
    void theViewResolverAnswers() throws Exception {
        InertiaViewResolver resolver = new InertiaViewResolver(pages);
        View view = java.util.Objects.requireNonNull(resolver.resolveViewName("tasks", Locale.ENGLISH));
        MockHttpServletResponse current = new MockHttpServletResponse();
        view.render(Map.of("name", "n"), pageRequest("GET", "/tasks"), current);
        MockHttpServletRequest old = pageRequest("GET", "/tasks");
        old.setQueryString("a=1");
        old.addHeader("X-Inertia-Version", "another build");
        MockHttpServletResponse anew = new MockHttpServletResponse();
        view.render(Map.of(), old, anew);

        assertThat(view.getContentType()).isEqualTo("text/html");
        assertThat(current.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(current.getContentAsString()).path("component").asString()).isEqualTo("tasks");
        assertThat(anew.getStatus()).isEqualTo(409);
        assertThat(anew.getHeader("X-Inertia-Location")).isEqualTo("/tasks?a=1");
        assertThat(anew.getHeader("Vary")).isEqualTo(VARY);
    }
}
